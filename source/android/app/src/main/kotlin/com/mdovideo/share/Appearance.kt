package com.mdovideo.share

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mdovideo.fluid.FluidEngine

private val shareFont=FontFamily(
    Font(R.font.share_regular,FontWeight.Normal),
    Font(R.font.share_medium,FontWeight.Medium),
    Font(R.font.share_bold,FontWeight.SemiBold),
    Font(R.font.share_bold,FontWeight.Bold)
)

internal fun shareTypography():Typography{
    val t=Typography()
    return t.copy(
        displayLarge=t.displayLarge.copy(fontFamily=shareFont),
        displayMedium=t.displayMedium.copy(fontFamily=shareFont),
        displaySmall=t.displaySmall.copy(fontFamily=shareFont),
        headlineLarge=t.headlineLarge.copy(fontFamily=shareFont),
        headlineMedium=t.headlineMedium.copy(fontFamily=shareFont),
        headlineSmall=t.headlineSmall.copy(fontFamily=shareFont),
        titleLarge=t.titleLarge.copy(fontFamily=shareFont),
        titleMedium=t.titleMedium.copy(fontFamily=shareFont),
        titleSmall=t.titleSmall.copy(fontFamily=shareFont),
        bodyLarge=t.bodyLarge.copy(fontFamily=shareFont),
        bodyMedium=t.bodyMedium.copy(fontFamily=shareFont),
        bodySmall=t.bodySmall.copy(fontFamily=shareFont),
        labelLarge=t.labelLarge.copy(fontFamily=shareFont),
        labelMedium=t.labelMedium.copy(fontFamily=shareFont),
        labelSmall=t.labelSmall.copy(fontFamily=shareFont)
    )
}

@Composable internal fun ShareAppearance(mode:String,change:(String)->Unit){
    val cs=MaterialTheme.colorScheme
    FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text("Aspetto",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            Text("Scegli il tema di Share",style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
            listOf("auto" to "Automatico","light" to "Chiaro","dark" to "Scuro").forEach{(value,label)->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable{change(value)},verticalAlignment=Alignment.CenterVertically){
                    RadioButton(selected=mode==value,onClick=null,modifier=Modifier.padding(12.dp))
                    Text(label,modifier=Modifier.padding(start=4.dp),color=cs.onSurface)
                }
            }
        }
    }
}
