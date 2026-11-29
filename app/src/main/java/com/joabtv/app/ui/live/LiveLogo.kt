package com.joabtv.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.joabtv.app.data.live.LiveChannel
import com.joabtv.app.ui.theme.Surface2

/**
 * Logo do canal num quadrado. Sem endereço, ou se a imagem não carregar, entram as iniciais do canal em cima de uma cor escura que sai do
 * nome (texto claro sobre fundo escuro, contraste acima de 7).
 */
@Composable
internal fun LiveLogo(
    channel: LiveChannel,
    modifier: Modifier = Modifier,
    corner: Dp = 10.dp,
    fontSize: TextUnit = 14.sp,
    pad: Dp = 4.dp,
) {
    var failed by remember(channel.logo) { mutableStateOf(false) }
    val hue = remember(channel.name) { channelHue(channel.name) }
    Box(modifier.clip(RoundedCornerShape(corner)).background(Surface2), contentAlignment = Alignment.Center) {
        if (channel.logo.isBlank() || failed) {
            Box(Modifier.fillMaxSize().background(Color.hsl(hue, .34f, .26f)), contentAlignment = Alignment.Center) {
                Text(
                    channelInitials(channel.name), color = Color.hsl(hue, .7f, .88f), fontSize = fontSize,
                    fontWeight = FontWeight.ExtraBold, maxLines = 1,
                )
            }
        } else {
            AsyncImage(
                channel.logo, channel.name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(pad), onError = { failed = true },
            )
        }
    }
}
