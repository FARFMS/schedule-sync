package com.schedulesync.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.schedulesync.app.AppContainer
import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.design.AppCard
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.Motion
import com.schedulesync.app.network.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 用户名校验镜像服务端（简报：正则 [a-z0-9_]{3,32}——本地先拦，服务端为准）。 */
private val UsernameRegex = Regex("[a-z0-9_]{3,32}")

/** 输入即滤非法字符：转小写 + 只留 [a-z0-9_] + 32 截断。 */
internal fun normalizeUsername(raw: String): String =
    raw.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(32)

/** 错误映射（简报逐字）：ApiException.code → 文案；其他（离线 IOException 等）→ 网络异常。 */
internal fun loginErrorText(code: String?): String = when (code) {
    "username_taken" -> "用户名已被注册"
    "weak_password" -> "密码太弱(≥6位)"
    "bad_credentials" -> "用户名或密码不对"
    else -> "网络异常，稍后再试"
}

/**
 * 登录/注册 overlay（简报结构级规格）：居中 AppCard，登录/注册两 tab 切换（Motion.TabMorph）；
 * 提交 loading → AuthRepository.login/register → 成功 haptic(SUCCESS) + state.dismissGate()（S-01 唯一出口）；
 * 未配对不会卡这里：登录后由 coordinator.unpaired 引导 Pairing overlay（MainActivity session 门）。
 */
@Composable
fun LoginOverlay(
    state: AppState,
    auth: AuthRepository = AppContainer.authRepo,
) {
    val scope = rememberCoroutineScope()
    var register by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var userError by remember { mutableStateOf<String?>(null) }
    var passError by remember { mutableStateOf<String?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)    // 不透明底（Task 10 C10⑧ 同口径）
            // S-01/A-02（T7 根因）：底层全量 pointer 消费——背景 Box 原本无 pointer 消费者，
            // 空白区点击经命中测试穿透到下层课表格 tap/长按（→ open(EditCourse/CourseDetail) 顶掉 Login 门）。
            .pointerInput(Unit) { detectTapGestures { } }
            // T-02 §3.3 键盘：卡片随 IME 上移不被键盘盖住。放在 pointerInput 之内（链末）——
            // 不透明底与全量点击消费仍是整个 fillMaxSize（门不削弱），只有子内容让位。
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        AppCard(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 登录/注册 tab：胶囊随 Motion.TabMorph 滑动 morph
                BoxWithConstraints(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    val half = maxWidth / 2
                    val progress by animateFloatAsState(
                        targetValue = if (register) 1f else 0f,
                        animationSpec = Motion.TabMorph,
                        label = "loginTabMorph",
                    )
                    Box(
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                            .offset { IntOffset((progress * (half - 8.dp).toPx()).roundToInt(), 0) }
                            .width(half - 8.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.surface),
                    )
                    Row(Modifier.fillMaxSize()) {
                        LoginTab(label = "登录", selected = !register, modifier = Modifier.weight(1f)) {
                            register = false
                            userError = null; passError = null; formError = null
                        }
                        LoginTab(label = "注册", selected = register, modifier = Modifier.weight(1f)) {
                            register = true
                            userError = null; passError = null; formError = null
                        }
                    }
                }

                // 用户名：输入即滤非法字符；失焦校验镜像服务端
                OutlinedTextField(
                    value = username,
                    onValueChange = { v ->
                        username = normalizeUsername(v)
                        if (userError != null) userError = null
                    },
                    label = { Text("用户名") },
                    singleLine = true,
                    isError = userError != null,
                    supportingText = userError?.let { msg ->
                        { Text(msg, color = MaterialTheme.colorScheme.error) }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusEvent { f ->
                            if (!f.isFocused && username.isNotEmpty() && !UsernameRegex.matches(username)) {
                                userError = "3-32 位，小写字母/数字/下划线"
                            }
                        },
                )

                // 密码：≥6，注册态提示
                OutlinedTextField(
                    value = password,
                    onValueChange = { v ->
                        password = v
                        if (passError != null) passError = null
                        if (formError != null) formError = null
                    },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = passError != null,
                    supportingText = when {
                        passError != null -> ({ Text(passError!!, color = MaterialTheme.colorScheme.error) })
                        register -> ({ Text("至少 6 位") })
                        else -> null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusEvent { f ->
                            if (!f.isFocused && password.isNotEmpty() && password.length < 6) {
                                passError = "密码至少 6 位"
                            }
                        },
                )

                // 注册态多一栏昵称（可空）
                if (register) {
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        label = { Text("昵称（可空）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                formError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Button(
                    onClick = {
                        val uErr = if (UsernameRegex.matches(username)) null else "3-32 位，小写字母/数字/下划线"
                        val pErr = if (password.length >= 6) null else "密码至少 6 位"
                        userError = uErr
                        passError = pErr
                        if (uErr != null || pErr != null) {
                            state.hapticSink(HapticLevel.WARNING)
                            return@Button
                        }
                        loading = true
                        scope.launch {
                            try {
                                if (register) {
                                    auth.register(username, password, nickname.trim().ifEmpty { null })
                                } else {
                                    auth.login(username, password)
                                }
                                state.hapticSink(HapticLevel.SUCCESS)
                                state.dismissGate()   // S-01：门唯一出口（close 对 Login 门已拒收）
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: ApiException) {
                                formError = loginErrorText(e.code)
                            } catch (_: Exception) {
                                formError = loginErrorText(null)   // 离线/传输失败
                            } finally {
                                loading = false
                            }
                        }
                    },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            Modifier.width(18.dp).height(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(if (register) "注册" else "登录")
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clickable(onClick = onClick).fillMaxHeight(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
        )
    }
}
