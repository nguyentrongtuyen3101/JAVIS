package com.jarvis.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.viewModels
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val Teal = Color(0xFF008080)
private val TealLight = Color(0xFF5CC8C8) // chữ và viền: #008080 trên nền đen hơi tối để đọc chữ nhỏ
private val Panel = Color(0xFF0C1515)
private val PanelBorder = Color(0xFF16302F)

private val JarvisColors = darkColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    secondary = TealLight,
    background = Color.Black,
    surface = Color.Black,
    onSurface = Color(0xFFECF4F4),
    onSurfaceVariant = Color(0xFF93A8A8),
    surfaceContainerHighest = Panel,
    outline = Color(0xFF2B4A4A),
    error = Color(0xFFFF9E9E),
)

class MainActivity : ComponentActivity() {
    private val vm: JarvisViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = JarvisColors) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding().padding(20.dp)) {
                        if (vm.showSettings) SettingsScreen(vm) else MainScreen(vm)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onVisible()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.onHidden()
    }
}

@Composable
private fun MainScreen(vm: JarvisViewModel) {
    val context = LocalContext.current
    val view = LocalView.current
    val busy = vm.phase == Phase.THINKING
    var afterMic by remember { mutableStateOf({}) }
    val askMic = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) afterMic() else vm.onMicDenied()
    }
    val withMic = { action: () -> Unit ->
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            afterMic = action
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    var typed by rememberSaveable { mutableStateOf("") }
    val send = {
        if (typed.isNotBlank() && !busy) {
            vm.ask(typed.trim())
            typed = ""
        }
    }

    // Giữ màn hình sáng trong lúc chờ Claude và khi rảnh tay (Android chỉ cho nghe khi app đang mở).
    val keepOn = busy || vm.handsFree
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Logo(40.dp)
            Text(
                "Jarvis",
                Modifier.weight(1f).padding(start = 12.dp),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(onClick = vm::newConversation) { Text("Cuộc mới", color = TealLight) }
            IconButton(onClick = { vm.showSettings = true }) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = "Cài đặt", tint = TealLight)
            }
        }
        Spacer(Modifier.height(12.dp))
        HandsFreeCard(vm.handsFree) { on ->
            if (on) withMic { vm.changeHandsFree(true) } else vm.changeHandsFree(false)
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                    .padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                if (vm.heard.isEmpty() && vm.answer.isEmpty()) {
                    Welcome(Modifier.align(Alignment.CenterHorizontally))
                }
                if (vm.heard.isNotEmpty()) {
                    Bubble(vm.heard, Modifier.align(Alignment.End).padding(start = 48.dp), mine = true)
                }
                if (vm.answer.isNotEmpty()) {
                    Bubble(vm.answer, Modifier.align(Alignment.Start).padding(end = 24.dp), error = vm.isError)
                }
                if (vm.ttsMissing) {
                    Text(
                        "Điện thoại chưa có giọng đọc tiếng Việt. Bạn cài Speech Services by Google, tải giọng tiếng Việt " +
                            "rồi mở lại app.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Text(
            when (vm.phase) {
                Phase.IDLE -> "Bấm để nói"
                Phase.STANDBY -> if (vm.overheard.isEmpty()) "Đang chờ bạn gọi Jarvis" else "Nghe thấy: ${vm.overheard}"
                Phase.LISTENING -> "Đang nghe, bấm để gửi ngay"
                Phase.THINKING -> if (vm.handsFree) "Đang làm, nói \"Jarvis dừng lại\" để huỷ" else "Đang xử lý, bấm để huỷ"
                Phase.SPEAKING -> "Đang đọc, bấm để dừng"
            },
            color = if (vm.phase == Phase.IDLE) MaterialTheme.colorScheme.onSurfaceVariant else TealLight,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        MicButton(vm.phase) { if (vm.phase == Phase.IDLE) withMic(vm::onMainButton) else vm.onMainButton() }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Hoặc gõ ở đây") },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = fieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            trailingIcon = {
                TextButton(
                    onClick = send,
                    enabled = typed.isNotBlank() && !busy,
                    colors = ButtonDefaults.textButtonColors(contentColor = TealLight),
                ) { Text("Gửi") }
            },
        )
    }
}

@Composable
private fun Logo(size: Dp) = Image(
    painterResource(R.drawable.logo),
    contentDescription = null,
    modifier = Modifier.size(size).clip(CircleShape).border(2.dp, Teal, CircleShape),
)

@Composable
private fun Welcome(modifier: Modifier) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Logo(148.dp)
    Spacer(Modifier.height(20.dp))
    Text("Chào bạn, cần tôi làm gì?", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
}

@Composable
private fun HandsFreeCard(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel)
            .border(1.dp, if (on) Teal else PanelBorder, RoundedCornerShape(20.dp))
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Rảnh tay", fontWeight = FontWeight.SemiBold)
            Text(
                "Gọi \"Jarvis ơi\" rồi nói việc cần làm",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun Bubble(text: String, modifier: Modifier, mine: Boolean = false, error: Boolean = false) {
    val shape = RoundedCornerShape(20.dp, 20.dp, if (mine) 4.dp else 20.dp, if (mine) 20.dp else 4.dp)
    Text(
        text,
        modifier.clip(shape).background(if (mine) Teal else Panel)
            .border(1.dp, if (mine) Teal else PanelBorder, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        color = when {
            mine -> Color.White
            error -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        },
        fontSize = if (mine) 16.sp else 19.sp,
        lineHeight = if (mine) 22.sp else 27.sp,
    )
}

/** Nút lớn. Đang nghe thì toả sóng, đang làm thì quay vòng, đang đọc thì hiện nút dừng. */
@Composable
private fun MicButton(phase: Phase, onClick: () -> Unit) {
    val stop = phase == Phase.THINKING || phase == Phase.SPEAKING
    Box(Modifier.size(160.dp), contentAlignment = Alignment.Center) {
        if (phase == Phase.LISTENING) Waves()
        if (phase == Phase.THINKING) CircularProgressIndicator(Modifier.size(132.dp), color = TealLight)
        Button(
            onClick = onClick,
            modifier = Modifier.size(112.dp),
            shape = CircleShape,
            border = BorderStroke(2.dp, if (phase == Phase.LISTENING) TealLight else Teal),
            colors = ButtonDefaults.buttonColors(containerColor = if (stop) Panel else Teal),
        ) {
            Icon(
                painterResource(if (stop) R.drawable.ic_stop else R.drawable.ic_mic),
                contentDescription = if (stop) "Dừng" else "Nói",
                modifier = Modifier.size(48.dp),
                tint = if (stop) TealLight else Color.White,
            )
        }
    }
}

@Composable
private fun Waves() {
    val wave by rememberInfiniteTransition(label = "nghe").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "sóng",
    )
    Canvas(Modifier.fillMaxSize()) {
        for (offset in listOf(0f, 0.5f)) {
            val t = (wave + offset) % 1f
            drawCircle(Teal.copy(alpha = 0.55f * (1 - t)), radius = 56.dp.toPx() + 24.dp.toPx() * t)
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Panel,
    unfocusedContainerColor = Panel,
    focusedBorderColor = TealLight,
    focusedLabelColor = TealLight,
    cursorColor = TealLight,
)

@Composable
private fun SettingsScreen(vm: JarvisViewModel) {
    var server by rememberSaveable { mutableStateOf(vm.settings.server) }
    // Không dùng rememberSaveable để token không bị ghi vào trạng thái của hệ thống.
    var token by remember { mutableStateOf(vm.settings.token) }
    var wakeWords by rememberSaveable { mutableStateOf(vm.settings.wakeWords) }
    BackHandler(enabled = vm.settings.token.isNotEmpty()) { vm.showSettings = false }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(48.dp)
            Text("Cài đặt", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.headlineMedium)
        }
        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = fieldColors(),
            label = { Text("Địa chỉ server") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = fieldColors(),
            label = { Text("Token (JARVIS_TOKEN trong server/.env)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        OutlinedTextField(
            value = wakeWords,
            onValueChange = { wakeWords = it },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = fieldColors(),
            label = { Text("Từ gọi khi rảnh tay, cách nhau bằng dấu phẩy") },
            supportingText = { Text("Nếu gọi mà không nhận, xem dòng \"Nghe thấy\" rồi thêm chữ đó vào đây.") },
        )
        Button(
            onClick = {
                vm.settings.save(server, token, wakeWords)
                vm.showSettings = false
            },
            enabled = server.isNotBlank() && token.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Lưu") }
    }
}
