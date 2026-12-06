package de.baumtv.app

import android.app.Application

class BaumTvApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
