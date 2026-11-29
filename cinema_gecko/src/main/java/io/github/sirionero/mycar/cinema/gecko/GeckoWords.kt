package io.github.sirionero.mycar.cinema.gecko

import io.github.sirionero.mycar.MyCarLog
import io.github.sirionero.mycar.Words

/**
 * What the Firefox engine tells the driver, in myCar's language (base module strings). The technical
 * reason, from Firefox, goes to the log in English instead of the screen.
 */
internal fun said(id: Int, failure: Throwable? = null): String {
    if (failure != null) MyCarLog.w("gecko: ${failure.javaClass.simpleName}: ${failure.message}", "CINEMA")
    return Words.get(id)
}
