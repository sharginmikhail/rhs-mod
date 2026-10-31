package com.mshar.rhstv

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Stroke icons from the mockup, 24x24 viewport. */
object RhsIcons {
  val Search = icon("M4 11a7 7 0 1 0 14 0a7 7 0 1 0 -14 0", "M20 20l-4-4")
  val Home = icon("M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z")
  val Series =
      icon("M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", "M8 21h8M12 17v4")
  val Film =
      icon(
          "M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
          "M7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4",
      )
  val Heart = icon(HEART)
  val HeartFilled = icon(HEART, fills = listOf(HEART))
  val User = icon("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0", "M4 21c1.5-4 4.5-6 8-6s6.5 2 8 6")
  val Mic =
      icon("M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3z", "M5 11a7 7 0 0 0 14 0M12 18v3")
  val Back10 = icon("M4 12a8 8 0 1 0 2.5-5.8", "M4 3v5h5")
  val Fwd10 = icon("M20 12a8 8 0 1 1-2.5-5.8", "M20 3v5h-5")
  val Audio = icon("M4 9h4l5-4v14l-5-4H4z", "M17 9a4 4 0 0 1 0 6")
  val Subtitles =
      icon(
          "M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z",
          "M7 15h4M13 15h4M7 11h10",
      )
  val Play = icon(fills = listOf("M7 4l13 8-13 8z"))
  val Pause = icon(fills = listOf("M7 4h3.5v16H7zM13.5 4H17v16h-3.5z"))
  val Next = icon("M19 5v14", fills = listOf("M5 5l10 7-10 7z"))
  val Grid = icon("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z")
  val Star = icon("M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z")

  private const val HEART = "M12 20s-7-4.5-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.5-7 10-7 10z"

  private fun icon(vararg strokes: String, fills: List<String> = emptyList()): ImageVector =
      ImageVector.Builder(
              defaultWidth = 24.dp,
              defaultHeight = 24.dp,
              viewportWidth = 24f,
              viewportHeight = 24f,
          )
          .apply {
            strokes.forEach {
              addPath(
                  pathData = addPathNodes(it),
                  stroke = SolidColor(Color.Black),
                  strokeLineWidth = 2f,
                  strokeLineCap = StrokeCap.Round,
                  strokeLineJoin = StrokeJoin.Round,
              )
            }
            fills.forEach { addPath(pathData = addPathNodes(it), fill = SolidColor(Color.Black)) }
          }
          .build()
}

/**
 * The TV focus treatment from the mockup: a sand ring just outside the element and a slight
 * zoom. Put it before the element's clickable so it sees that element's focus (and its
 * children's, so a text field keeps the ring while typing).
 */
@Composable
fun Modifier.tvFocus(
    corner: Dp,
    zoom: Float = 1.06f,
    onFocused: (() -> Unit)? = null,
): Modifier {
  var focused by remember { mutableStateOf(false) }
  val scale by animateFloatAsState(if (focused) zoom else 1f, label = "focus-zoom")
  return this.onFocusChanged {
        if (it.hasFocus != focused) {
          focused = it.hasFocus
          if (focused) onFocused?.invoke()
        }
      }
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .drawWithContent {
        drawContent()
        if (focused) {
          val width = 2.5.dp.toPx()
          val gap = width / 2
          drawRoundRect(
              color = Rhs.Focus,
              topLeft = Offset(-gap, -gap),
              size = Size(size.width + 2 * gap, size.height + 2 * gap),
              cornerRadius = CornerRadius(corner.toPx() + gap),
              style = Stroke(width),
          )
        }
      }
}

/** Clickable without a ripple: on a TV the focus ring is the feedback. */
@Composable
fun Modifier.tvClick(onClick: () -> Unit): Modifier =
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick,
    )

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    height: Dp = 36.dp,
    iconTint: Color = Color.White,
) {
  Row(
      modifier
          .tvFocus(height / 2, zoom = 1.04f)
          .height(height)
          .clip(CircleShape)
          .background(if (primary) Rhs.Accent else Rhs.Glass)
          .tvClick(onClick)
          .padding(horizontal = 18.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
  ) {
    if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = iconTint)
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
  }
}

@Composable
fun RoundIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    background: Color = Rhs.Glass,
    tint: Color = Rhs.Text,
) {
  Box(
      modifier
          .tvFocus(size / 2)
          .size(size)
          .clip(CircleShape)
          .background(background)
          .tvClick(onClick),
      contentAlignment = Alignment.Center,
  ) {
    Icon(icon, description, Modifier.size(size * 0.45f), tint = tint)
  }
}

/**
 * A text field that behaves on a remote: arrows pass over it like over a button, OK opens the
 * on-screen keyboard, and the keyboard's action key closes it and calls [onImeAction]. Typing
 * on a hardware keyboard while it is focused starts editing right away.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: () -> Unit = {},
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    height: Dp = 38.dp,
    fontSize: Int = 13,
    editSignal: Int = 0,
) {
  val inner = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  var editing by remember { mutableStateOf(false) }

  fun startEditing() {
    editing = true
    inner.requestFocus()
    keyboard?.show()
  }

  // Bumped by the previous field's "Далее", so the keyboard stays up for this one.
  androidx.compose.runtime.LaunchedEffect(editSignal) { if (editSignal > 0) runCatching { startEditing() } }

  Row(
      modifier
          .tvFocus(10.dp, zoom = 1.02f)
          .height(height)
          .clip(RoundedCornerShape(10.dp))
          .background(Rhs.Field)
          .onKeyEvent { event ->
            val char = event.nativeKeyEvent.unicodeChar
            if (!editing && event.type == KeyEventType.KeyDown && char > ' '.code) {
              onValueChange(value + char.toChar())
              startEditing()
              true
            } else false
          }
          .tvClick { startEditing() }
          .padding(horizontal = 13.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    leading?.invoke()
    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
      if (value.isEmpty()) {
        Text(placeholder, color = Rhs.Muted, fontSize = fontSize.sp, maxLines = 1)
      }
      BasicTextField(
          value = value,
          onValueChange = onValueChange,
          singleLine = true,
          textStyle = TextStyle(fontFamily = Manrope, fontSize = fontSize.sp, color = Rhs.Text),
          cursorBrush = SolidColor(Rhs.Focus),
          visualTransformation =
              if (password) PasswordVisualTransformation() else VisualTransformation.None,
          keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
          keyboardActions =
              KeyboardActions(
                  onAny = {
                    keyboard?.hide()
                    editing = false
                    onImeAction()
                  }),
          modifier =
              Modifier.fillMaxWidth()
                  .focusRequester(inner)
                  .focusProperties { canFocus = editing }
                  .onFocusChanged { if (!it.isFocused && editing) editing = false },
      )
    }
    trailing?.invoke()
  }
}

/** Poster or still from the catalog; a tinted block with the title while it loads or if absent. */
@Composable
fun Artwork(url: String?, title: String, modifier: Modifier = Modifier, showTitle: Boolean = true, fadeMs: Int = 0) {
  Box(modifier.background(tintFor(title))) {
    if (showTitle) {
      Text(
          title,
          fontFamily = Unbounded,
          fontWeight = FontWeight.Bold,
          fontSize = 12.sp,
          lineHeight = 14.sp,
          maxLines = 3,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.align(Alignment.BottomStart).padding(11.dp),
      )
    }
    if (!url.isNullOrBlank()) {
      AsyncImage(
          model = ImageRequest.Builder(LocalPlatformContext.current).data(url).crossfade(fadeMs).build(),
          contentDescription = title,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
      )
    }
  }
}

private val Tints =
    listOf(0xFF4A3328, 0xFF253441, 0xFF2E3B27, 0xFF3D2539, 0xFF3B3522, 0xFF402A26).map { Color(it) }

private fun tintFor(key: String): Color = Tints[(key.hashCode() and 0x7fffffff) % Tints.size]

/** 16:9 card with a progress bar, for "continue watching" and episode rows. */
@Composable
fun WideCard(
    video: Video,
    title: String,
    caption: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 200.dp,
    onFocused: (() -> Unit)? = null,
    badge: String? = null,
) {
  Column(modifier.width(width), verticalArrangement = Arrangement.spacedBy(7.dp)) {
    Box(
        Modifier.tvFocus(9.dp, onFocused = onFocused)
            .fillMaxWidth()
            .height(width * 9 / 16)
            .clip(RoundedCornerShape(9.dp))
            .tvClick(onClick)) {
          Artwork(video.previewUrl, title, Modifier.fillMaxSize())
          if (badge != null) {
            Text(
                badge,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier =
                    Modifier.padding(9.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Rhs.Scrim)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
          val progress = video.progress
          if (progress > 0f) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Rhs.Track)) {
              Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Rhs.Focus))
            }
          }
        }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
      if (caption.isNotEmpty()) {
        Text(caption, color = Rhs.Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
      }
    }
  }
}

/** 2:3 poster card for catalog rows and grids. */
@Composable
fun PosterCard(
    video: Video,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 125.dp,
    onFocused: (() -> Unit)? = null,
    details: Boolean = true,
) {
  Column(modifier.width(width), verticalArrangement = Arrangement.spacedBy(5.dp)) {
    Box(
        Modifier.tvFocus(8.dp, onFocused = onFocused)
            .fillMaxWidth()
            .height(width * 3 / 2)
            .clip(RoundedCornerShape(8.dp))
            .tvClick(onClick)) {
          Artwork(video.previewUrl, video.title, Modifier.fillMaxSize())
          video.kindLabel?.let {
            Text(
                it,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier =
                    Modifier.padding(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Rhs.Scrim)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
            )
          }
        }
    Text(video.title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (details) Text(video.subtitle, color = Rhs.Muted, fontSize = 10.sp, maxLines = 1)
  }
}

/** The original's sidebar sections, in its order. */
enum class NavItem(val label: String, val icon: ImageVector) {
  Search("Поиск", RhsIcons.Search),
  Home("Главная", RhsIcons.Home),
  Catalog("Каталог", RhsIcons.Grid),
  Movies("Фильмы", RhsIcons.Film),
  Series("Сериалы", RhsIcons.Series),
  Recommendations("Рекомендации", RhsIcons.Star),
  Favorites("Избранное", RhsIcons.Heart),
  Profile("Профиль", RhsIcons.User),
}

// The rail's icons sit inside the TV-safe area (TVs may crop the outer ~3% of the picture);
// the content starts right after them, with no empty strip in between.
private val RAIL = 52.dp
private val RAIL_OPEN = 210.dp

/** Distance from the screen's top and bottom edges that TVs never crop. */
val SAFE_V = 27.dp

/**
 * A section screen: the nav rail on the left and [content]. The rail takes focus only by
 * pressing Left at the content's left edge, so Up/Down through the rows never slip into it;
 * while it has focus it opens over the content and names every section.
 */
@Composable
fun RailScaffold(selected: NavItem, onNav: (NavItem) -> Unit, content: @Composable BoxScope.() -> Unit) {
  var railActive by remember { mutableStateOf(false) }
  val railFocus = remember { NavItem.entries.associateWith { FocusRequester() } }
  val focusManager = LocalFocusManager.current
  // A screen with nothing to focus (loading, empty, a network error) would leave the remote
  // nowhere to go, and every press would vanish: the rail takes focus then.
  var anyFocus by remember { mutableStateOf(false) }
  LaunchedEffect(anyFocus) {
    if (anyFocus) return@LaunchedEffect
    kotlinx.coroutines.delay(500)
    railActive = true
    runCatching { railFocus.getValue(selected).requestFocus() }
  }
  Box(Modifier.fillMaxSize().background(Rhs.Ground).onFocusChanged { anyFocus = it.hasFocus }.focusGroup()) {
    Box(
        Modifier.padding(start = RAIL).fillMaxSize().onKeyEvent { e ->
          // Bubbling, so a text field moving its cursor gets the arrow first.
          if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionLeft) return@onKeyEvent false
          if (!focusManager.moveFocus(FocusDirection.Left)) {
            railActive = true
            runCatching { railFocus.getValue(selected).requestFocus() }
          }
          true
        },
        content = content,
    )
    NavRail(
        selected,
        onNav,
        open = railActive,
        canFocus = { railActive },
        focus = railFocus,
        // focusGroup: the rail as a whole, so hasFocus covers every item, not just the first.
        modifier = Modifier.onFocusChanged { if (!it.hasFocus) railActive = false }.focusGroup(),
    )
  }
}

@Composable
fun NavRail(
    selected: NavItem,
    onSelect: (NavItem) -> Unit,
    modifier: Modifier = Modifier,
    open: Boolean = false,
    canFocus: () -> Boolean = { true },
    focus: Map<NavItem, FocusRequester> = remember { NavItem.entries.associateWith { FocusRequester() } },
) {
  val width by androidx.compose.animation.core.animateDpAsState(if (open) RAIL_OPEN else RAIL, label = "rail")
  Column(
      modifier
          .width(width)
          .fillMaxHeight()
          .background(if (open) Color(0xF70F0D0C) else Color.Transparent)
          .padding(top = SAFE_V, bottom = SAFE_V, start = 14.dp, end = 6.dp),
  ) {
    Image(
        painterResource(R.drawable.rhs_logo),
        contentDescription = "Red Head Sound",
        modifier = Modifier.padding(start = 3.dp).width(26.dp),
        contentScale = ContentScale.FillWidth,
    )
    Spacer(Modifier.height(24.dp))
    // Up and Down walk the rail in order and stop at its ends, never jumping into the content.
    val order = NavItem.entries
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      order.filter { it != NavItem.Profile }.forEach { item ->
        NavButton(item, item == selected, open, onSelect, canFocus, focus, order)
      }
    }
    Spacer(Modifier.weight(1f))
    NavButton(NavItem.Profile, selected == NavItem.Profile, open, onSelect, canFocus, focus, order)
  }
}

@Composable
private fun NavButton(
    item: NavItem,
    active: Boolean,
    open: Boolean,
    onSelect: (NavItem) -> Unit,
    canFocus: () -> Boolean,
    focus: Map<NavItem, FocusRequester>,
    order: List<NavItem>,
) {
  val i = order.indexOf(item)
  Row(
      Modifier.focusRequester(focus.getValue(item))
          .focusProperties {
            this.canFocus = canFocus()
            up = order.getOrNull(i - 1)?.let { focus.getValue(it) } ?: FocusRequester.Cancel
            down = order.getOrNull(i + 1)?.let { focus.getValue(it) } ?: FocusRequester.Cancel
          }
          .tvFocus(10.dp, zoom = 1.03f)
          .height(32.dp)
          .then(if (open) Modifier.fillMaxWidth() else Modifier.width(32.dp))
          .clip(RoundedCornerShape(10.dp))
          .background(if (active) Rhs.Raised else Color.Transparent)
          .tvClick { onSelect(item) }
          .padding(start = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Icon(item.icon, item.label, Modifier.size(16.dp), tint = if (active) Rhs.Focus else Rhs.Muted)
    if (open) {
      Text(
          item.label,
          fontSize = 13.sp,
          fontWeight = FontWeight.SemiBold,
          color = if (active) Rhs.Focus else Rhs.Text,
          maxLines = 1,
      )
    }
  }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
  Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = modifier.padding(bottom = 11.dp))
}

@Composable
fun Chip(text: String, modifier: Modifier = Modifier, background: Color = Rhs.Glass, color: Color = Rhs.Text) {
  Text(
      text,
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold,
      color = color,
      modifier =
          modifier.clip(RoundedCornerShape(4.dp)).background(background).padding(horizontal = 6.dp, vertical = 2.dp),
  )
}

@Composable
fun QrCode(text: String, size: Dp, modifier: Modifier = Modifier) {
  val bitmap = remember(text) { qrBitmap(text, 600) }
  Image(
      bitmap.asImageBitmap(),
      contentDescription = "QR-код для входа",
      filterQuality = FilterQuality.None,
      modifier = modifier.size(size),
  )
}

private fun qrBitmap(text: String, px: Int): Bitmap {
  val matrix =
      QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, mapOf(EncodeHintType.MARGIN to 1))
  val pixels = IntArray(px * px) { if (matrix[it % px, it / px]) 0xFF111111.toInt() else -1 }
  return Bitmap.createBitmap(pixels, px, px, Bitmap.Config.ARGB_8888)
}

/** A screen's state in words; with [onRetry] (after an error), a "Повторить" button that takes focus. */
@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
  Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
      Text(text, color = Rhs.Muted, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 48.dp))
      if (onRetry != null) {
        val focus = remember { FocusRequester() }
        PillButton("Повторить", onClick = onRetry, modifier = Modifier.focusRequester(focus))
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
      }
    }
  }
}

val ScreenPadding = PaddingValues(start = 32.dp, end = 32.dp)
