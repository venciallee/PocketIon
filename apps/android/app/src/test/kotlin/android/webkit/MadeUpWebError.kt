package android.webkit

/** An error as a web view reports it. It stands in this package because only Android itself can make one. */
class MadeUpWebError(private val code: Int, private val words: String) : WebResourceError() {
    override fun getErrorCode(): Int = code
    override fun getDescription(): CharSequence = words
}
