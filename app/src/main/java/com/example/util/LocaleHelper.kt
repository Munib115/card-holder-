package com.example.util

import android.content.Context
import android.content.res.Configuration
import com.example.data.AppLanguage
import java.util.Locale

object LocaleHelper {

    fun wrapContext(base: Context, language: AppLanguage): Context {
        val locale = when (language) {
            AppLanguage.SYSTEM -> return base
            AppLanguage.ENGLISH -> Locale("en")
            AppLanguage.URDU -> Locale("ur")
        }
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    fun isRtl(context: Context): Boolean =
        context.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
}
