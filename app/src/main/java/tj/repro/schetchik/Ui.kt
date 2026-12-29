package tj.repro.schetchik

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class Palette(val screen: Color, val card: Color, val field: Color, val text: Color, val sub: Color, val blue: Color, val green: Color, val red: Color)

val White = Palette(Color(0xFFF5F5F7), Color.White, Color(0xFFF0F0F2), Color(0xFF101012), Color(0xFF6B6B73), Color(0xFF0A66E8), Color(0xFF0B8457), Color(0xFFD92D20))
val Black = Palette(Color.Black, Color(0xFF1C1C1F), Color(0xFF2B2B2F), Color(0xFFF2F2F4), Color(0xFFA0A0A8), Color(0xFF5B9DFF), Color(0xFF4CD39B), Color(0xFFFF7B70))
val LocalPalette = staticCompositionLocalOf { White }

val Kind.color: Color get() = when (this) {
    Kind.PERSON -> Color(0xFF3F8CFF); Kind.BOX -> Color(0xFFF09A2A); Kind.SACK -> Color(0xFF22B07D)
}

@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) {
    val p = if (dark) Black else White
    val on = if (dark) Color.Black else Color.White
    val scheme = if (dark) darkColorScheme(primary = p.blue, onPrimary = on, background = p.screen, surface = p.card, onSurface = p.text, surfaceContainerHigh = p.card, onSurfaceVariant = p.sub)
    else lightColorScheme(primary = p.blue, onPrimary = on, background = p.screen, surface = p.card, onSurface = p.text, surfaceContainerHigh = p.card, onSurfaceVariant = p.sub)
    CompositionLocalProvider(LocalPalette provides p) { MaterialTheme(colorScheme = scheme, content = content) }
}

@Composable
fun Label(text: String, size: Int = 16, color: Color = LocalPalette.current.text, bold: Boolean = false, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, color = color, fontSize = size.sp, lineHeight = (size * 1.3f).sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, textAlign = align)

@Composable
fun Note(text: String) = Label(text, 14, LocalPalette.current.sub)

/** Экран с крупным заголовком. */
@Composable
fun Page(title: String, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().background(LocalPalette.current.screen).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Label(title, 32, modifier = Modifier.padding(start = 10.dp, top = 22.dp, bottom = 6.dp))
    content()
    Spacer(Modifier.size(12.dp))
}

@Composable
fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(LocalPalette.current.card).padding(18.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
) {
    if (title != null) Label(title, 18, bold = true)
    content()
}

@Composable
fun Action(text: String, modifier: Modifier = Modifier, main: Boolean = false, color: Color? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier.heightIn(min = 50.dp).clip(RoundedCornerShape(16.dp)).background(if (main) color ?: p.blue else p.field)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val onMain = if (p === Black || color != null) Color.Black else Color.White
        Label(text, 16, if (main) onMain else color ?: p.text, bold = true, align = TextAlign.Center)
    }
}

@Composable
fun Choice(items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.field).padding(4.dp)) {
        items.forEachIndexed { i, s ->
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (i == selected) p.blue else Color.Transparent).clickable { onSelect(i) }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Label(s, 14, if (i == selected) (if (p === Black) Color.Black else Color.White) else p.text, bold = i == selected, align = TextAlign.Center) }
        }
    }
}

@Composable
fun Toggle(title: String, note: String? = null, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    val p = LocalPalette.current
    Column(Modifier.weight(1f)) { Label(title); if (note != null) Note(note) }
    Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = p.blue, checkedThumbColor = p.card, uncheckedTrackColor = p.field, uncheckedThumbColor = p.sub, uncheckedBorderColor = p.sub))
}

@Composable
fun Input(label: String, value: String, type: KeyboardType = KeyboardType.Text, hidden: Boolean = false, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    TextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = p.field, unfocusedContainerColor = p.field, focusedTextColor = p.text, unfocusedTextColor = p.text,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, unfocusedLabelColor = p.sub, focusedLabelColor = p.blue,
        ),
    )
}
