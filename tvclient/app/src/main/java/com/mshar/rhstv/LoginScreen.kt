package com.mshar.rhstv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(api: RhsApi, session: Session, onSignedIn: () -> Unit) {
  var login by rememberSaveable { mutableStateOf("") }
  var password by rememberSaveable { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var passwordEdit by remember { mutableStateOf(0) }
  val scope = rememberCoroutineScope()
  val loginFocus = remember { FocusRequester() }
  val passwordFocus = remember { FocusRequester() }
  val submitFocus = remember { FocusRequester() }
  val qrUrl = remember { api.qrUrl() }

  // The phone confirms the QR login on the site; the TV only polls for the result.
  LaunchedEffect(Unit) {
    while (true) {
      delay(3000)
      val token = runCatching { api.checkQrLogin() }.getOrNull()
      if (token != null) {
        session.token = token
        onSignedIn()
        return@LaunchedEffect
      }
    }
  }
  LaunchedEffect(Unit) { runCatching { loginFocus.requestFocus() } }

  fun submit() {
    if (busy) return
    if (login.isBlank() || password.isEmpty()) {
      error = "Введите почту и пароль"
      return
    }
    scope.launch {
      busy = true
      error = null
      try {
        session.token = api.login(login.trim(), password)
        onSignedIn()
      } catch (e: Exception) {
        error = errorText(e)
      } finally {
        busy = false
      }
    }
  }

  Column(Modifier.fillMaxSize().background(Rhs.Ground).padding(start = 80.dp, top = 55.dp, end = 60.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
      Image(
          painterResource(R.drawable.rhs_logo),
          contentDescription = "Red Head Sound",
          modifier = Modifier.width(35.dp),
          contentScale = ContentScale.FillWidth,
      )
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Вход в RHS", fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 28.sp)
        Text("Один раз — дальше телевизор помнит вас", color = Rhs.Muted, fontSize = 12.sp)
      }
    }
    Spacer(Modifier.height(48.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(210.dp).clip(RoundedCornerShape(14.dp)).background(Color.White).padding(12.dp)) {
        QrCode(qrUrl, 186.dp)
      }
      Spacer(Modifier.width(28.dp))
      Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        Step(1, "Наведите камеру телефона на код")
        Step(2, "Войдите на сайте redheadsound.studio")
        Step(3, "Подтвердите вход — телевизор откроется сам")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
          Box(Modifier.size(7.dp).clip(CircleShape).background(Rhs.Focus))
          Text("Ждём подтверждения с телефона…", color = Rhs.Muted, fontSize = 11.sp)
        }
      }
      Spacer(Modifier.width(40.dp))
      Box(Modifier.width(1.dp).height(210.dp).background(Rhs.Glass))
      Spacer(Modifier.width(40.dp))
      Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Почта и пароль", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text("Почта", color = Rhs.Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        TvTextField(
            value = login,
            onValueChange = { login = it },
            placeholder = "you@example.com",
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            onImeAction = {
              runCatching { passwordFocus.requestFocus() }
              passwordEdit++
            },
            modifier = Modifier.fillMaxWidth().focusRequester(loginFocus),
        )
        Text("Пароль", color = Rhs.Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        TvTextField(
            value = password,
            onValueChange = { password = it },
            placeholder = "Пароль от redheadsound.studio",
            password = true,
            editSignal = passwordEdit,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            onImeAction = {
              runCatching { submitFocus.requestFocus() }
              submit()
            },
            modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus),
        )
        Spacer(Modifier.height(4.dp))
        PillButton(
            if (busy) "Входим…" else "Войти",
            onClick = ::submit,
            primary = true,
            height = 38.dp,
            modifier = Modifier.fillMaxWidth().focusRequester(submitFocus),
        )
        error?.let { Text(it, color = Color(0xFFFF8A73), fontSize = 11.sp) }
        Text("Забыли пароль? Восстановление — на сайте redheadsound.studio", color = Rhs.Muted, fontSize = 10.sp)
      }
    }
  }
}

@Composable
private fun Step(number: Int, text: String) {
  Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
    Box(Modifier.size(26.dp).clip(CircleShape).background(Rhs.Accent), contentAlignment = Alignment.Center) {
      Text("$number", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
    Text(text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 3.dp))
  }
}
