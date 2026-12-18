package com.ollie.fourkhdhub

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class FourKHdHubPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(FourKHdHubProvider())
    }
}
