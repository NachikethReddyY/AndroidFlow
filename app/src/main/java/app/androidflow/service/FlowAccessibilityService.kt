package app.androidflow.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.androidflow.AppGraph
import app.androidflow.core.CorrectionLearner
import app.androidflow.core.PipelineResult
import app.androidflow.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Draws the floating mic bubble, inserts dictated text into the focused field and learns from corrections. */
class FlowAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var running = false
            private set
        private const val HIDE_DELAY_MS = 1_500L
    }

    /** What we were dictating into when recording started. */
    private class Target(val pkg: String?, val windowId: Int, val node: AccessibilityNodeInfo?, val text: String, val selStart: Int, val selEnd: Int)

    private class Inserted(val before: String, val start: Int, val end: Int, val piece: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private val settings get() = AppGraph.get().settings.settings.value

    private var bubble: BubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var dragStartX = 0
    private var dragStartY = 0
    private var dragging = false
    private var panel: View? = null
    private var panelHide: Runnable? = null
    private var target: Target? = null
    private var lastHandled: PipelineResult? = null
    private var lastRecordingState = false
    private var warmed = false
    private var learnJob: Job? = null
    private val hideRunnable = Runnable { evaluate(allowHideDelay = false) }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) hideNow() else evaluate()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        wm = getSystemService(WindowManager::class.java)
        Dictation.pruneHistory()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        }, RECEIVER_NOT_EXPORTED)
        scope.launch { Dictation.state.collect { onSession(it) } }
        scope.launch { Dictation.notices.collect { toast(it) } }
        scope.launch { Dictation.autoStopped.collect { toast("Time limit reached, typing what you said") } }
        scope.launch {
            AppGraph.get().settings.settings.map { listOf(it.bubbleEnabled, it.bubbleSizeDp, it.holdToTalk, it.bubbleRight, it.bubbleYFraction) }
                .distinctUntilChanged().collect { if (!dragging) { rebuildBubble(); evaluate() } }
        }
    }

    override fun onDestroy() {
        running = false
        runCatching { unregisterReceiver(screenReceiver) }
        hideNow(); removePanel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bubble?.let { applyPosition(it) }
    }

    // ── Focus tracking ──────────────────────────────────────────────────────

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> { trackCursor(event); onTextChanged(event) }
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> trackCursor(event)
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> evaluate()
        }
    }

    /** Last cursor position the focused field reported through events (more reliable than node selection). */
    private var tracked: TextInserter.Tracked? = null

    private fun trackCursor(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        val len = event.text?.firstOrNull()?.length ?: event.itemCount.takeIf { it >= 0 } ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED ->
                if (event.fromIndex >= 0) tracked = TextInserter.Tracked(pkg, event.fromIndex, event.toIndex.coerceAtLeast(event.fromIndex), len)
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ->
                if (event.fromIndex >= 0) {
                    val c = event.fromIndex + event.addedCount
                    tracked = TextInserter.Tracked(pkg, c, c, len)
                }
        }
    }

    private fun findFocusedEditable(): AccessibilityNodeInfo? {
        val roots = ArrayList<AccessibilityNodeInfo>()
        runCatching {
            windows.orEmpty().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.forEach { w -> w.root?.let(roots::add) }
        }
        rootInActiveWindow?.let(roots::add)
        for (root in roots) {
            val f = runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
            if (f != null && f.isEditable) return f
        }
        return null
    }

    private fun isPassword(n: AccessibilityNodeInfo) = n.isPassword || InputKinds.isPasswordInputType(n.inputType)

    private fun evaluate(allowHideDelay: Boolean = true) {
        if (!settings.bubbleEnabled || getSystemService(KeyguardManager::class.java).isKeyguardLocked) { hideNow(); return }
        val n = findFocusedEditable()
        val pkg = n?.packageName?.toString()
        when {
            pkg == packageName -> hideNow()
            n == null -> if (allowHideDelay) scheduleHide() else hideNow()
            isPassword(n) -> hideNow()
            else -> {
                handler.removeCallbacks(hideRunnable)
                Dictation.targetPackage = pkg
                showBubble()
            }
        }
    }

    private fun busy() = Dictation.state.value.let { it is SessionState.Recording || it == SessionState.Processing }

    private fun scheduleHide() {
        if (bubble == null || busy()) return
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, HIDE_DELAY_MS)
    }

    private fun hideNow() {
        handler.removeCallbacks(hideRunnable)
        if (busy()) return
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null; bubbleParams = null
    }

    // ── Bubble window ───────────────────────────────────────────────────────

    private fun showBubble() {
        if (bubble != null) return
        val disc = Overlays.dp(this, settings.bubbleSizeDp.toFloat()).toInt()
        val v = BubbleView(this, disc)
        v.holdToTalk = settings.holdToTalk
        v.callbacks = bubbleCallbacks
        val lp = WindowManager.LayoutParams(
            v.viewPx, v.viewPx, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        bubble = v; bubbleParams = lp
        applyPosition(v)
        runCatching { wm.addView(v, lp) }.onFailure { bubble = null; bubbleParams = null; return }
        if (!warmed) { warmed = true; AppGraph.get().scope.launch { runCatching { AppGraph.get().engine.warmUp() } } }
        syncBubble(Dictation.state.value)
    }

    private fun rebuildBubble() {
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null; bubbleParams = null
    }

    private fun screen() = wm.currentWindowMetrics.bounds

    private fun applyPosition(v: BubbleView) {
        val lp = bubbleParams ?: return
        val b = screen()
        lp.x = if (settings.bubbleRight) b.width() - v.viewPx else 0
        lp.y = (settings.bubbleYFraction.coerceIn(0f, 1f) * (b.height() - v.viewPx)).toInt()
        if (v.isAttachedToWindow) runCatching { wm.updateViewLayout(v, lp) }
    }

    private val bubbleCallbacks = object : BubbleView.Callbacks {
        override fun onDown() {
            val lp = bubbleParams ?: return
            dragStartX = lp.x; dragStartY = lp.y
        }
        override fun onTap() { toggleDictation() }
        override fun onShortTap() {
            if (Dictation.state.value is SessionState.Recording) toggleDictation() else toast("Press and hold to talk")
        }
        override fun onHoldStart() { if (!busy()) toggleDictation() }
        override fun onHoldEnd() { if (Dictation.state.value is SessionState.Recording) Dictation.stop() }
        override fun onLongPress() { showMenu() }
        override fun onDrag(dx: Float, dy: Float) {
            val lp = bubbleParams ?: return
            val v = bubble ?: return
            dragging = true
            val b = screen()
            lp.x = (dragStartX + dx).toInt().coerceIn(0, b.width() - v.viewPx)
            lp.y = (dragStartY + dy).toInt().coerceIn(0, b.height() - v.viewPx)
            runCatching { wm.updateViewLayout(v, lp) }
        }
        override fun onDragEnd() {
            val lp = bubbleParams ?: return
            val v = bubble ?: return
            val b = screen()
            val right = lp.x + v.viewPx / 2 > b.width() / 2
            val frac = lp.y.toFloat() / (b.height() - v.viewPx).coerceAtLeast(1)
            lp.x = if (right) b.width() - v.viewPx else 0
            runCatching { wm.updateViewLayout(v, lp) }
            dragging = false
            AppGraph.get().settings.update { it.copy(bubbleRight = right, bubbleYFraction = frac.coerceIn(0f, 1f)) }
        }
    }

    private fun toggleDictation() {
        if (!Dictation.isRecording()) {
            if (busy()) return
            Dictation.dismiss()
            captureTarget()
        }
        Dictation.toggle(this, DictationTarget.FOCUSED_FIELD)
    }

    private fun captureTarget() {
        val n = findFocusedEditable()
        target = if (n != null) {
            val hint = n.isShowingHintText
            Target(n.packageName?.toString(), n.windowId, n,
                if (hint) "" else n.text?.toString().orEmpty(), n.textSelectionStart, n.textSelectionEnd)
        } else null
        Dictation.targetPackage = target?.pkg ?: Dictation.targetPackage
    }

    // ── Session state → UI and insertion ────────────────────────────────────

    private fun syncBubble(s: SessionState) {
        val v = bubble ?: return
        when (s) {
            is SessionState.Recording -> {
                if (s.target != DictationTarget.FOCUSED_FIELD) return
                val max = RecordingLimit.maxSeconds(settings.maxRecordingMinutes)
                v.setRecording(s.level, s.seconds, RecordingLimit.countdown(max, s.seconds))
            }
            SessionState.Processing -> v.setMode(BubbleView.Mode.PROCESSING)
            else -> v.setMode(BubbleView.Mode.IDLE)
        }
    }

    private fun onSession(s: SessionState) {
        val recording = s is SessionState.Recording && s.target == DictationTarget.FOCUSED_FIELD
        if (recording && !lastRecordingState && target == null) captureTarget()
        lastRecordingState = recording
        if (recording && bubble == null) showBubble()
        syncBubble(s)
        when (s) {
            is SessionState.Done -> if (s.target == DictationTarget.FOCUSED_FIELD && !s.inserted && s.result !== lastHandled) {
                lastHandled = s.result
                scope.launch { deliver(s.result) }
            }
            is SessionState.Failed -> {
                target = null
                showPanel(Overlays.pill(this, s.message, if (s.canRetry) "Retry" else null) {
                    removePanel(); Dictation.retry(this)
                }, 8_000) { Dictation.dismiss() }
            }
            SessionState.Idle -> { target = null; if (bubble != null) evaluate() }
            else -> Unit
        }
    }

    private suspend fun deliver(result: PipelineResult) {
        val t = target
        target = null
        val node = pickNode(t)
        val ins = if (node != null) insert(node, result.text) else null
        Dictation.reportInserted(result, ins != null)
        if (ins != null) {
            bubble?.setMode(BubbleView.Mode.DONE)
            if (settings.haptics) Haptics.tick(this)
            delay(700)
            Dictation.dismiss()
            if (settings.autoLearn) startLearning(node!!, ins, result.text)
        } else {
            Dictation.dismiss()
            showCopyCard(result.text)
        }
    }

    /** The field to type into: the currently focused one in the same app, else the original one if it is still valid. */
    private fun pickNode(t: Target?): AccessibilityNodeInfo? {
        val pkg = t?.pkg ?: return null
        findFocusedEditable()?.let { if (it.packageName?.toString() == pkg && !isPassword(it)) return it }
        val orig = t.node ?: return null
        if (orig.refresh() && orig.isEditable && !isPassword(orig) && orig.packageName?.toString() == pkg) return orig
        return null
    }

    private suspend fun insert(node: AccessibilityNodeInfo, text: String): Inserted? {
        node.refresh()
        val old = if (node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val (selStart, selEnd) = TextInserter.chooseSelection(
            old, node.packageName?.toString(), node.textSelectionStart, node.textSelectionEnd, tracked,
        )
        val r = TextInserter.compute(old, selStart, selEnd, text)
        val piece = r.text.substring(r.insertStart, r.insertEnd)
        val setArgs = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, r.text) }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs)) {
            val sel = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, r.cursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, r.cursor)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
            delay(150)
            node.refresh()
            val now = node.text?.toString().orEmpty()
            if (now.contains(text.trim())) return Inserted(now, r.insertStart, r.insertEnd, piece)
        }
        return paste(node, piece, text)
    }

    private suspend fun paste(node: AccessibilityNodeInfo, piece: String, text: String): Inserted? {
        val cm = getSystemService(ClipboardManager::class.java)
        val previous = cm.primaryClip
        cm.setPrimaryClip(ClipData.newPlainText("dictation", piece))
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        handler.postDelayed({
            if (previous != null) cm.setPrimaryClip(previous) else cm.clearPrimaryClip()
        }, 500)
        if (!ok) return null
        delay(150)
        node.refresh()
        val now = node.text?.toString().orEmpty()
        val at = now.lastIndexOf(text.trim())
        return if (at >= 0) {
            val start = if (at > 0 && now[at - 1] == ' ' && piece.startsWith(" ")) at - 1 else at
            Inserted(now, start, at + text.trim().length, piece)
        } else Inserted(now, now.length, now.length, piece)
    }

    // ── Learning from corrections ───────────────────────────────────────────

    private var session: CorrectionSession? = null
    private var watchNode: AccessibilityNodeInfo? = null
    private var watchPkg: String? = null

    private fun startLearning(node: AccessibilityNodeInfo, ins: Inserted, dictated: String) {
        learnJob?.cancel()
        val now = System.currentTimeMillis()
        val inserted = dictated.trim()
        // The watched region is the inserted text itself, without any leading space we added.
        val lead = ins.piece.length - ins.piece.trimStart().length
        session = CorrectionSession(ins.before, ins.start + lead, ins.end, inserted, now)
        watchNode = node; watchPkg = node.packageName?.toString()
        learnJob = scope.launch {
            while (true) {
                delay(1_000)
                val s = session ?: break
                val t = System.currentTimeMillis()
                if (s.expired(t)) break
                val region = s.settled(t) ?: continue
                learn(s.inserted, region)
                break
            }
            session = null; watchNode = null
        }
    }

    private fun onTextChanged(event: AccessibilityEvent) {
        val s = session ?: return
        if (event.packageName?.toString() != watchPkg) return
        val src = event.source ?: return
        if (watchNode != null && src != watchNode) return
        val text = src.text?.toString() ?: return
        s.onText(text, System.currentTimeMillis())
    }

    private fun learn(inserted: String, edited: String) {
        val corrections = CorrectionLearner.learn(inserted, edited).filter { it.confident }
        if (corrections.isEmpty()) return
        val g = AppGraph.get()
        val changed = g.vocabulary.learn(corrections, System.currentTimeMillis())
        if (changed.isEmpty()) return
        val summary = corrections.joinToString(", ") { "${it.heard} → ${it.corrected}" }
        showPanel(Overlays.pill(this, "Learned: $summary", "Undo") {
            corrections.forEach { g.vocabulary.removeVariant(it.corrected, it.heard) }
            removePanel()
        }, 4_000)
    }

    // ── Panels (toast pill, Copy card, menu) ────────────────────────────────

    private fun toast(message: String) = showPanel(Overlays.pill(this, message), 2_500)

    private fun showMenu() {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (busy()) items += "Cancel" to { removePanel(); Dictation.cancel() }
        items += "Open AndroidFlow" to {
            removePanel()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        showPanel(Overlays.menu(this, items), 5_000)
    }

    private fun showCopyCard(text: String) {
        showPanel(Overlays.copyCard(this, text, onCopy = {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("dictation", text))
            removePanel()
        }, onDismiss = { removePanel() }), 8_000)
    }

    private fun showPanel(view: View, millis: Long, onGone: (() -> Unit)? = null) {
        removePanel()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = Overlays.dp(this@FlowAccessibilityService, 150f).toInt() }
        if (runCatching { wm.addView(view, lp) }.isFailure) return
        panel = view
        val r = Runnable { if (panel === view) removePanel(); onGone?.invoke() }
        panelHide = r
        handler.postDelayed(r, millis)
    }

    private fun removePanel() {
        panelHide?.let { handler.removeCallbacks(it) }
        panelHide = null
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
    }
}
