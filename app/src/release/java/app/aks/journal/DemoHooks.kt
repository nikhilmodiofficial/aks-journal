package app.aks.journal

/** Release builds have no demo hooks. */
object DemoHooks {
    @Suppress("UNUSED_PARAMETER")
    fun handle(activity: MainActivity, model: AksModel, intent: android.content.Intent): Boolean = false
}
