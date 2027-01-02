package com.adrielmusic.app.ui.screens

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.ArtistOrigin
import com.adrielmusic.app.data.BandMember
import com.adrielmusic.app.data.PlacedArtist
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.WorldArtists
import com.adrielmusic.app.data.countryName
import com.adrielmusic.app.data.flagOf
import com.adrielmusic.app.ui.ArtistAbout
import com.adrielmusic.app.ui.ArtistPage
import com.adrielmusic.app.ui.ArtistPicture
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.PhotoState
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.WorldMap
import com.adrielmusic.app.ui.rememberOnline
import com.adrielmusic.app.ui.searchable
import com.adrielmusic.app.ui.songCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.ln

fun artistCount(count: Int) = if (count == 1) "1 artista" else "$count artistas"

/** Biblioteca, Países: o mapa em cima e, embaixo, a lista dos países. */
@Composable
fun CountriesPane(world: WorldArtists, searching: Boolean, onCountry: (String) -> Unit) {
    val context = LocalContext.current
    val map by produceState<WorldMap?>(null) { value = withContext(Dispatchers.Default) { WorldMap.of(context) } }
    var empty by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(empty) { if (empty != null) { delay(3_500); empty = null } }
    val counts = remember(world) { world.countries.associate { it.code to it.artists.size } }
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(max = 460.dp).aspectRatio(1.2f).clip(RoundedCornerShape(18.dp))) {
            map?.let { MapCanvas(it, counts, Modifier.fillMaxSize()) { code -> if (code in counts) { empty = null; onCountry(code) } else empty = code } }
            empty?.let {
                Surface(Modifier.align(Alignment.TopCenter).padding(10.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text("${flagOf(it)} ${countryName(it)}: nenhum artista da sua biblioteca", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp)) {
            item {
                val grey = MaterialTheme.colorScheme.onSurfaceVariant
                Text("${artistCount(world.total)} em ${if (world.countries.size == 1) "1 país" else "${world.countries.size} países"}", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
                if (world.waiting > 0) Text(if (searching) "Procurando o país de ${artistCount(world.waiting)}. Precisa de internet." else "A procura do país está desligada em Configurações.", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = grey)
            }
            items(world.countries, key = { it.code }) { country -> CountryRow(flagOf(country.code), country.name, artistCount(country.artists.size)) { onCountry(country.code) } }
            if (world.unknown.isNotEmpty()) item(key = "sem") { CountryRow("", "Sem país", artistCount(world.unknown.size) + ". Toque para escolher") { onCountry("") } }
        }
    }
}

@Composable
private fun CountryRow(flag: String, name: String, detail: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.width(44.dp)) { if (flag.isEmpty()) Icon(Icons.Rounded.Public, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) else Text(flag, style = MaterialTheme.typography.headlineSmall) }
    Column(Modifier.weight(1f)) {
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Onde o mapa está: [zoom] 1 mostra o mundo inteiro; [x] e [y] são o ponto do mapa no meio da tela. */
private class MapView {
    var zoom by mutableFloatStateOf(1f)
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
    var size by mutableStateOf(Size.Zero)
    /** Quantos pixels tem uma unidade do mapa. */
    val scale get() = minOf(size.width / (2.04f * WorldMap.HALF_WIDTH), size.height / (2.04f * WorldMap.HALF_HEIGHT)) * zoom
    fun toMap(p: Offset) = Offset((p.x - size.width / 2) / scale + x, (p.y - size.height / 2) / scale + y)
    fun toScreen(px: Float, py: Float) = Offset((px - x) * scale + size.width / 2, (py - y) * scale + size.height / 2)

    /** Muda o zoom sem tirar do lugar o ponto que está embaixo do dedo. */
    fun change(factor: Float, center: Offset, pan: Offset = Offset.Zero) {
        if (size.width == 0f) return
        val under = toMap(center)
        zoom = (zoom * factor).coerceIn(1f, MOST)
        x = under.x - (center.x + pan.x - size.width / 2) / scale
        y = under.y - (center.y + pan.y - size.height / 2) / scale
        // O mundo não sai da tela.
        val roomX = maxOf(WorldMap.HALF_WIDTH - size.width / scale / 2, WorldMap.HALF_WIDTH * (1 - 1 / zoom))
        val roomY = maxOf(WorldMap.HALF_HEIGHT - size.height / scale / 2, WorldMap.HALF_HEIGHT * (1 - 1 / zoom))
        x = x.coerceIn(-roomX, roomX)
        y = y.coerceIn(-roomY, roomY)
    }

    companion object { const val MOST = 60f }
}

/** O mapa, que se move com um dedo e aumenta com dois, com o toque duplo ou com os botões. */
@Composable
internal fun MapCanvas(map: WorldMap, counts: Map<String, Int>, modifier: Modifier = Modifier, onCountry: (String) -> Unit) {
    val view = remember { MapView() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val open by rememberUpdatedState(onCountry)
    val pins by rememberUpdatedState(counts)
    fun zoomBy(factor: Float, center: Offset) {
        scope.launch {
            var before = 1f
            animate(1f, factor, animationSpec = tween(260)) { now, _ -> view.change(now / before, center); before = now }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val sea = lerp(scheme.surface, scheme.primary, 0.14f)
    val land = lerp(scheme.surface, scheme.onSurface, 0.36f)
    val border = lerp(scheme.surface, scheme.onSurface, 0.06f)
    val most = counts.values.maxOrNull() ?: 1
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds().testTag("mapa").semantics { contentDescription = "Mapa-múndi com os artistas da biblioteca. A lista dos países está embaixo" }
                .onSizeChanged { view.size = Size(it.width.toFloat(), it.height.toFloat()); view.change(1f, Offset.Zero) }
                .pointerInput(Unit) { detectTransformGestures { center, pan, zoom, _ -> view.change(zoom, center, pan) } }
                .pointerInput(map) {
                    detectTapGestures(onDoubleTap = { zoomBy(2.5f, it) }) { p ->
                        // O número vem antes do chão: ele pode estar por cima do vizinho.
                        val pin = visiblePins(map, pins, view::toScreen, PIN.toPx()).minByOrNull { (_, at) -> (at - p).getDistance() }?.takeIf { (_, at) -> (at - p).getDistance() <= 18.dp.toPx() }
                        val spot = view.toMap(p)
                        (pin?.first ?: map.at(spot.x, spot.y, 22.dp.toPx() / view.scale)?.code)?.let { open(it) }
                    }
                },
        ) {
            val scale = view.scale
            if (scale <= 0f) return@Canvas
            drawRect(lerp(scheme.surface, Color.Black, 0.25f))
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                fun stroke(color: Color, width: Float) { paint.style = Paint.Style.STROKE; paint.strokeWidth = width / scale; paint.strokeJoin = Paint.Join.ROUND; paint.color = color.toArgb() }
                native.save()
                native.translate(size.width / 2, size.height / 2)
                native.scale(scale, scale)
                native.translate(-view.x, -view.y)
                paint.style = Paint.Style.FILL; paint.color = sea.toArgb()
                native.drawPath(map.outline, paint)
                stroke(scheme.onSurface.copy(alpha = 0.1f), 0.6.dp.toPx())
                native.drawPath(map.grid, paint)
                val a = view.toMap(Offset.Zero); val b = view.toMap(Offset(size.width, size.height))
                val window = RectF(a.x, a.y, b.x, b.y)
                // De longe, menos pontos; de perto, só o que aparece.
                val seen = map.countries.filter { RectF.intersects(window, it.bounds) }
                for (country in seen) {
                    val path = if (view.zoom < 2.2f) country.simple else country.detailed
                    val count = counts[country.code] ?: 0
                    paint.style = Paint.Style.FILL
                    paint.color = (if (count == 0) land else lerp(land, scheme.primary, 0.5f + 0.5f * (ln(1f + count) / ln(1f + most)))).toArgb()
                    native.drawPath(path, paint)
                    stroke(border, 0.7.dp.toPx())
                    native.drawPath(path, paint)
                }
                native.restore()

                paint.style = Paint.Style.FILL
                paint.textAlign = Paint.Align.CENTER
                val placed = mutableListOf<RectF>()
                fun label(text: String, at: Offset, size: Float, color: Color) {
                    paint.textSize = size
                    val half = paint.measureText(text) / 2
                    val box = RectF(at.x - half, at.y - size, at.x + half, at.y + size * 0.3f)
                    if (placed.any { RectF.intersects(it, box) }) return
                    placed += box
                    paint.setShadowLayer(3.dp.toPx(), 0f, 0f, scheme.surface.toArgb())
                    paint.color = color.toArgb()
                    native.drawText(text, at.x, at.y, paint)
                    paint.clearShadowLayer()
                }
                val shown = visiblePins(map, counts, view::toScreen, PIN.toPx())
                shown.forEach { (_, at) -> placed += RectF(at.x - PIN.toPx(), at.y - PIN.toPx(), at.x + PIN.toPx(), at.y + PIN.toPx()) }
                for ((code, at) in shown) {
                    paint.color = scheme.onSurface.toArgb()
                    native.drawCircle(at.x, at.y, PIN.toPx(), paint)
                    paint.color = scheme.surface.toArgb()
                    paint.textSize = 11.dp.toPx()
                    paint.isFakeBoldText = true
                    native.drawText("${counts[code]}", at.x, at.y + 4.dp.toPx(), paint)
                    paint.isFakeBoldText = false
                }
                if (view.zoom >= 2.2f) {
                    for ((code, at) in shown) label(countryName(code), at + Offset(0f, PIN.toPx() + 13.dp.toPx()), 12.dp.toPx(), scheme.onSurface)
                    // O nome dos outros aparece quando cabe dentro deles.
                    for (country in seen) if (country.code !in counts && country.code.isNotBlank()) {
                        val name = countryName(country.code)
                        paint.textSize = 11.dp.toPx()
                        if (paint.measureText(name) < country.bounds.width() * scale || view.zoom > 25f) label(name, view.toScreen(country.x, country.y), 11.dp.toPx(), scheme.onSurface.copy(alpha = 0.85f))
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val middle = Offset(view.size.width / 2, view.size.height / 2)
            @Composable fun Control(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, enabled: Boolean, action: () -> Unit) =
                FilledTonalIconButton(action, Modifier.size(40.dp), enabled) { Icon(icon, name) }
            if (view.zoom > 1.01f) Control(Icons.Rounded.Public, "Ver o mundo inteiro", true) { zoomBy(1f / view.zoom, middle) }
            Control(Icons.Rounded.Add, "Aumentar o mapa", view.zoom < MapView.MOST) { zoomBy(2f, middle) }
            Control(Icons.Rounded.Remove, "Diminuir o mapa", view.zoom > 1.01f) { zoomBy(0.5f, middle) }
        }
    }
}

private val PIN = 10.dp

/** O número de artistas de cada país. Os que ficariam por cima de um maior só aparecem com mais zoom. */
private fun visiblePins(map: WorldMap, counts: Map<String, Int>, toScreen: (Float, Float) -> Offset, radius: Float): List<Pair<String, Offset>> {
    val shown = mutableListOf<Pair<String, Offset>>()
    for ((code, _) in counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })) {
        val country = map[code] ?: continue
        val at = toScreen(country.x, country.y)
        if (shown.none { (_, other) -> hypot(other.x - at.x, other.y - at.y) < radius * 2.1f }) shown += code to at
    }
    return shown
}

/** Os artistas de um país, cada um com a biografia. Com o código vazio, os que estão sem país. */
@Composable
fun CountryScreen(code: String, world: WorldArtists, members: Map<String, List<BandMember>>, onBack: () -> Unit, onArtist: (String) -> Unit, loadPage: suspend (String) -> ArtistPage, loadPhoto: suspend (String) -> PhotoState, onChoose: (String, String) -> Unit) {
    val artists = if (code.isEmpty()) world.unknown else world.countries.firstOrNull { it.code == code }?.artists.orEmpty()
    // O que já foi carregado continua ao rolar a lista.
    val pages = remember { mutableStateMapOf<String, ArtistPage>() }
    val photos = remember { mutableStateMapOf<String, PhotoState>() }
    var choosing by remember { mutableStateOf<PlacedArtist?>(null) }
    val online = rememberOnline()
    Column(Modifier.fillMaxSize()) {
        ScreenBar(if (code.isEmpty()) "Sem país" else "${flagOf(code)} ${countryName(code)}".trim(), onBack)
        if (world.loaded && artists.isEmpty()) return@Column EmptyState(Icons.Rounded.Public, "Nenhum artista", if (code.isEmpty()) "Todos os artistas têm país." else "Nenhum artista da sua biblioteca é deste país.")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text(
                    artistCount(artists.size) + if (code.isEmpty()) ". Os acervos não dizem de onde são. Toque no lápis para escolher." else "", Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(artists, key = { it.name.lowercase() }) { artist ->
                val name = artist.name
                var tries by remember { mutableIntStateOf(0) }
                LaunchedEffect(name, online, tries) {
                    if (photos[name] !is PhotoState.Found) photos[name] = loadPhoto(name)
                    if (pages[name] !is ArtistPage.Found) pages[name] = loadPage(name)
                }
                Column(Modifier.padding(top = 14.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { onArtist(name) }.padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        ArtistPicture(name, photos[name] ?: PhotoState.Loading, online, artist.songs.firstNotNullOfOrNull { it.artworkPath }, Modifier.size(64.dp).clip(CircleShape))
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            val grey = MaterialTheme.colorScheme.onSurfaceVariant
                            if (artist.detail.isNotEmpty()) Text(artist.detail, style = MaterialTheme.typography.bodyMedium, color = grey)
                            Text(songCount(artist.songs.size), style = MaterialTheme.typography.bodyMedium, color = grey)
                        }
                        IconButton({ choosing = artist }) { Icon(Icons.Rounded.Edit, "Escolher o país de $name", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    ArtistAbout(name, pages[name] ?: ArtistPage.Loading) { pages.remove(name); tries++ }
                    val band = members[comparable(name)].orEmpty()
                    BandMembers(band)
                    if (band.isEmpty() && artist.origin?.kind == ArtistOrigin.FORMED) Text("Os acervos não dizem quem são os integrantes.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    choosing?.let { artist -> CountryDialog(artist.name, { choosing = null }) { onChoose(artist.name, it) } }
}

/** Cada integrante do grupo com a bandeira, o país e o que toca. */
@Composable
fun BandMembers(members: List<BandMember>) {
    if (members.isEmpty()) return
    var all by rememberSaveable { mutableStateOf(false) }
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp)) {
            val (former, now) = members.partition { it.isFormer }
            @Composable fun Group(title: String, people: List<BandMember>) {
                if (people.isEmpty()) return
                Text(title, Modifier.padding(top = if (title == "Integrantes") 0.dp else 12.dp), style = MaterialTheme.typography.titleMedium)
                for (one in people) Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(40.dp)) { if (one.country.isEmpty()) Icon(Icons.Rounded.Public, null, tint = soft) else Text(flagOf(one.country), style = MaterialTheme.typography.titleLarge) }
                    Column(Modifier.weight(1f)) {
                        Text(one.name, style = MaterialTheme.typography.bodyLarge)
                        Text(one.origin, style = MaterialTheme.typography.bodyMedium, color = soft)
                        if (one.roles.isNotEmpty()) Text(one.roles.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodySmall, color = soft)
                    }
                }
            }
            Group("Integrantes", if (all) now else now.take(FEW))
            Group("Já fizeram parte", if (all) former else former.take((FEW - now.size).coerceAtLeast(0)))
            if (members.size > FEW) TextButton({ all = !all }) { Text(if (all) "Mostrar menos" else "Ver todos os ${members.size}") }
        }
    }
}

private const val FEW = 8

private val allCountries by lazy { java.util.Locale.getISOCountries().map { it to countryName(it) }.sortedWith(compareBy(java.text.Collator.getInstance(java.util.Locale("pt", "BR"))) { it.second }) }

/** Em ordem alfabética, sem ligar para acentos. */
internal fun countriesNamed(query: String) = allCountries.filter { query.searchable() in it.second.searchable() }

@Composable
private fun CountryDialog(artist: String, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(query) { countriesNamed(query) }
    AlertDialog(
        onDismiss, title = { Text("País de $artist") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Nome do país") }, singleLine = true)
                LazyColumn(Modifier.fillMaxWidth().height(320.dp).padding(top = 8.dp)) {
                    items(found, key = { it.first }) { (code, name) -> Text("${flagOf(code)}  $name", Modifier.fillMaxWidth().clickable { onChoose(code); onDismiss() }.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}
