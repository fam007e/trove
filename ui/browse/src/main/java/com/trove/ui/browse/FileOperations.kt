package com.trove.ui.browse

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Scope for operations that change files. A view scope is cancelled on rotation
 * or when the tab scrolls away, which would stop a move halfway. This one lives
 * as long as the process; it does not survive the system killing the app.
 */
object FileOperations {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
}
