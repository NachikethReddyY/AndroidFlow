package app.androidflow.service

/** Pure inputType checks (values copied from android.text.InputType so they run in JVM tests). */
object InputKinds {
    private const val MASK_CLASS = 0x0000000f
    private const val MASK_VARIATION = 0x00000ff0
    private const val CLASS_TEXT = 0x1
    private const val CLASS_NUMBER = 0x2
    private const val TEXT_VISIBLE_PASSWORD = 0x90
    private const val TEXT_WEB_PASSWORD = 0xe0
    private const val TEXT_PASSWORD = 0x80
    private const val NUMBER_PASSWORD = 0x10

    fun isPasswordInputType(inputType: Int): Boolean {
        val cls = inputType and MASK_CLASS
        val variation = inputType and MASK_VARIATION
        return when (cls) {
            CLASS_TEXT -> variation == TEXT_PASSWORD || variation == TEXT_VISIBLE_PASSWORD || variation == TEXT_WEB_PASSWORD
            CLASS_NUMBER -> variation == NUMBER_PASSWORD
            else -> false
        }
    }
}
