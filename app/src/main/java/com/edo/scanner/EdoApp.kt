package com.edo.scanner

import android.app.Application

class EdoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Cloud.init(this)
    }
}
