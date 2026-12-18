package com.b612.echoes

import com.b612.echoes.content.HomeStage
import androidx.compose.ui.unit.dp
import com.b612.echoes.ui.FlightDeck
import com.b612.echoes.ui.SystemPanel
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        val deck = FlightDeck()
        DefaultStage {
            PicoTheme {
                HomeStage(deck)
            }
        }
        WindowContainer(
            id = FlightDeck.PANEL_ID, form = Form.Planar,
            defaultSize = WindowContainerSize(width = 520.dp, height = 600.dp),
        ) {
            PicoTheme { SystemPanel(deck) }
        }
    }
