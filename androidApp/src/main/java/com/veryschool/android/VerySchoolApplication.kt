package com.veryschool.android

import android.app.Application

class VerySchoolApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Firebase инициализируется автоматически через google-services.json
    }
}
