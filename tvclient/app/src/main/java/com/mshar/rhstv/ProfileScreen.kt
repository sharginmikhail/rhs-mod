package com.mshar.rhstv

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Профиль: the subscription as the original's "Подписка" screen shows it (plan, active until,
 * auto-renewal), with a QR to the site for paying or changing the plan.
 */
@Composable
fun ProfileScreen(api: RhsApi, onNav: (NavItem) -> Unit, onSignOut: () -> Unit) {
  val context = androidx.compose.ui.platform.LocalContext.current
  val updater = remember { AppUpdater(context) }
  var updateState by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
  var user by remember { mutableStateOf<UserInfo?>(null) }
  var error by remember { mutableStateOf<String?>(null) }
  var confirm by remember { mutableStateOf(false) }
  var confirmLogout by remember { mutableStateOf(false) }
  var busy by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()

  suspend fun reload() {
    runCatching { api.user() }.onSuccess { user = it; error = null }.onFailure { error = errorText(it) }
  }
  LaunchedEffect(Unit) { reload() }

  RailScaffold(NavItem.Profile, onNav) {
    Row(Modifier.fillMaxSize().padding(start = ROW_START, top = 32.dp, end = 48.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Профиль", fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 26.sp)
        val u = user
        if (u == null) {
          Text(error ?: "Загрузка…", color = Rhs.Muted, fontSize = 13.sp)
        } else {
          Text(u.name, fontSize = 18.sp, fontWeight = FontWeight.Bold)
          u.email?.let { Text(it, color = Rhs.Muted, fontSize = 12.sp) }
          Spacer(Modifier.height(4.dp))
          SubscriptionCard(u, busy, onToggleAutoRenew = { confirm = true })
        }
        Spacer(Modifier.height(4.dp))
        Text("Устройство: ${deviceName()} · ${widevineSummary()}", color = Rhs.Muted, fontSize = 11.sp)
        Text("RHS MY ${BuildConfig.VERSION_NAME}", color = Rhs.Muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          when (val s = updateState) {
            UpdateState.Idle -> {
              PillButton("Проверить обновление", onClick = {
                scope.launch {
                  updateState = UpdateState.Checking
                  val info = runCatching { updater.checkForUpdate() }.getOrNull()
                  updateState = if (info != null) UpdateState.Available(info) else UpdateState.Error("У вас последняя версия")
                }
              }, height = 30.dp)
            }
            UpdateState.Checking -> {
              Text("Проверка обновлений…", color = Rhs.Muted, fontSize = 11.sp)
            }
            is UpdateState.Available -> {
              PillButton("Обновить до ${s.info.versionName}", primary = true, height = 30.dp, onClick = {
                scope.launch {
                  updateState = UpdateState.Downloading(0f, s.info)
                  runCatching {
                    val file = updater.downloadUpdate(s.info) { progress ->
                      updateState = UpdateState.Downloading(progress, s.info)
                    }
                    updateState = UpdateState.ReadyToInstall(file, s.info)
                    updater.installUpdate(file)
                  }.onFailure {
                    updateState = UpdateState.Error(it.message ?: "Ошибка скачивания")
                  }
                }
              })
            }
            is UpdateState.Downloading -> {
              Text("Загрузка: ${(s.progress * 100).toInt()}%", color = Rhs.Focus, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            is UpdateState.ReadyToInstall -> {
              PillButton("Установить ${s.info.versionName}", primary = true, height = 30.dp, onClick = {
                updater.installUpdate(s.file)
              })
            }
            is UpdateState.Error -> {
              Text(s.message, color = Rhs.Muted, fontSize = 11.sp)
              PillButton("Повторить", onClick = { updateState = UpdateState.Idle }, height = 28.dp)
            }
          }
        }
        if (updateState is UpdateState.Available) {
          val info = (updateState as UpdateState.Available).info
          if (info.changelog.isNotBlank()) {
            Text(info.changelog.take(120), color = Rhs.Soft, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 3)
          }
        }
        // Asks first: focus can land here, and one stray OK must not sign out.
        PillButton("Выйти из аккаунта", onClick = { confirmLogout = true })
      }
      Column(Modifier.width(200.dp).padding(top = 52.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(170.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp)) {
          QrCode(RhsApi.SUBSCRIPTION_URL, 150.dp)
        }
        Text(
            "Сменить тариф, оплатить или отменить подписку — на сайте. Наведите камеру телефона на код.",
            color = Rhs.Muted,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
      }
    }

    if (confirmLogout) {
      ConfirmDialog(
          title = "Выйти из аккаунта?",
          text = "Чтобы снова смотреть, понадобится войти по QR-коду или паролю.",
          confirmLabel = "Выйти",
          onConfirm = {
            confirmLogout = false
            scope.launch {
              api.logout()
              onSignOut()
            }
          },
          onDismiss = { confirmLogout = false },
      )
    }
    val u = user
    if (confirm && u != null) {
      ConfirmDialog(
          title = if (u.autoRenew) "Отключить автопродление?" else "Включить автопродление?",
          text =
              if (u.autoRenew) "Подписка будет действовать до конца оплаченного срока и не продлится сама."
              else "Подписка будет продлеваться автоматически с привязанной карты.",
          confirmLabel = if (u.autoRenew) "Отключить" else "Включить",
          onConfirm = {
            confirm = false
            scope.launch {
              busy = true
              runCatching { api.setAutoRenew(!u.autoRenew) }.onFailure { error = errorText(it) }
              reload()
              busy = false
            }
          },
          onDismiss = { confirm = false },
      )
    }
  }
}

@Composable
private fun SubscriptionCard(user: UserInfo, busy: Boolean, onToggleAutoRenew: () -> Unit) {
  Column(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Rhs.Field).padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(7.dp),
  ) {
    Text("Подписка", color = Rhs.Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    val sub = user.subscription
    if (sub == null) {
      Text("Нет активной подписки", fontSize = 18.sp, fontWeight = FontWeight.Bold)
      Text("Оформить её можно на сайте — по QR-коду справа.", color = Rhs.Soft, fontSize = 12.sp)
      return@Column
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(sub.plan ?: "Тариф", fontSize = 20.sp, fontWeight = FontWeight.Bold)
      sub.price?.let { Chip(it) }
      Chip(
          when {
            sub.cancelled -> "Отменена"
            sub.active -> "Активна"
            else -> "Не активна"
          },
          background = if (sub.active && !sub.cancelled) Rhs.Accent else Rhs.Glass,
      )
    }
    val until = sub.nextPayment?.let(::russianDate)
    val left = user.remainingDays?.let { " · осталось ${daysWord(it)}" }.orEmpty()
    if (until != null) {
      Text(
          (if (user.autoRenew && !sub.cancelled) "Следующее списание $until" else "Действует до $until") + left,
          color = Rhs.Soft,
          fontSize = 13.sp,
      )
    }
    Text(
        "Автопродление: ${if (user.autoRenew) "включено" else "выключено"}" +
            if (user.hasCard) " · карта привязана" else " · карта не привязана",
        color = Rhs.Soft,
        fontSize = 13.sp,
    )
    Spacer(Modifier.height(4.dp))
    // Auto-renewal charges the linked card; with no card there is nothing to switch on.
    if (user.autoRenew || user.hasCard) {
      PillButton(
          when {
            busy -> "Сохраняю…"
            user.autoRenew -> "Отключить автопродление"
            else -> "Включить автопродление"
          },
          onClick = { if (!busy) onToggleAutoRenew() },
      )
    } else {
      Text("Чтобы включить автопродление, привяжите карту на сайте — по QR-коду справа.", color = Rhs.Muted, fontSize = 12.sp)
    }
  }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
  val cancel = remember { FocusRequester() }
  BackHandler(onBack = onDismiss)
  LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
  Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
    Column(
        Modifier.width(460.dp).clip(RoundedCornerShape(16.dp)).background(Rhs.Raised).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
      Text(text, color = Rhs.Soft, fontSize = 13.sp, lineHeight = 18.sp)
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
        PillButton("Отмена", onClick = onDismiss, modifier = Modifier.focusRequester(cancel))
        PillButton(confirmLabel, onClick = onConfirm, primary = true)
      }
    }
  }
}

/** "2026-11-21" -> "21.11.2026". */
private fun russianDate(iso: String): String =
    iso.split('-').takeIf { it.size == 3 }?.let { (y, m, d) -> "$d.$m.$y" } ?: iso

private fun daysWord(n: Int): String =
    "$n " +
        when {
          n % 10 == 1 && n % 100 != 11 -> "день"
          n % 10 in 2..4 && n % 100 !in 12..14 -> "дня"
          else -> "дней"
        }
