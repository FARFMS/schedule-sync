package com.schedulesync.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.schedulesync.app.AppContainer
import com.schedulesync.app.auth.AuthRepository
import com.schedulesync.app.design.AppCard
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.Motion
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.network.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 用户名校验镜像服务端（简报：正则 [a-z0-9_]{3,32}——本地先拦，服务端为准）。 */
private val UsernameRegex = Regex("[a-z0-9_]{3,32}")

/** 输入即滤非法字符：转小写 + 只留 [a-z0-9_] + 32 截断。 */
internal fun normalizeUsername(raw: String): String =
    raw.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(32)

/**
 * 错误映射（D2 修订）：
 * - 其余已知业务码走既有表（表优先，服务端 message 不顶掉）；
 * - `code == "bad_request"`（或无信封、仅 status=400）且服务端 message 非空 → **透传 message**
 *   （不再落 else「网络异常」谎报）；
 * - 网络真异常（IOException 等非 ApiException，code/status 均 null）→ 原文案。
 */
internal fun loginErrorText(
    code: String?,
    serverMessage: String? = null,
    status: Int? = null,
): String = when (code) {
    "username_taken" -> "用户名已被注册"
    "weak_password" -> "密码太弱(≥6位)"
    "bad_credentials" -> "用户名或密码不对"
    else ->
        if ((code == "bad_request" || status == 400) && !serverMessage.isNullOrBlank()) serverMessage
        else "网络异常，稍后再试"
}

/**
 * 行内动态校验（§3.2.4「失焦即校验，扩展到输入即校验」）：**空值不报错**——
 * 还没输入不算错（提交时由按钮的严格校验兜底），非空才判格式。
 * 用户名镜像服务端 [UsernameRegex]，密码 ≥6 位；文案与提交态一致（同一套措辞）。
 */
internal fun liveUsernameError(value: String): String? =
    if (value.isNotEmpty() && !UsernameRegex.matches(value)) "3-32 位，小写字母/数字/下划线" else null

internal fun livePasswordError(value: String): String? =
    if (value.isNotEmpty() && value.length < 6) "密码至少 6 位" else null

/** D3 确认密码行内/提交态共用文案（单一来源，避免两处措辞漂移）。 */
private const val ConfirmMismatchMsg = "两次输入的密码不一致"

/**
 * D3 行内校验（与 [liveUsernameError]/[livePasswordError] 同款口径）：**空值不报错**——
 * 还没输入不算错（提交时由严格校验兜底），非空且与密码不一致才报错。
 */
internal fun liveConfirmError(password: String, confirm: String): String? =
    if (confirm.isNotEmpty() && confirm != password) ConfirmMismatchMsg else null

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
    var confirm by remember { mutableStateOf("") }        // D3：确认密码（仅注册分支消费）
    var userError by remember { mutableStateOf<String?>(null) }
    var passError by remember { mutableStateOf<String?>(null) }
    var confirmError by remember { mutableStateOf<String?>(null) }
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
                // 登录/注册 tab：胶囊随 Motion.TabMorph 滑动 morph（动效归 M3/T-13，消费保持现状）。
                // T2/A-06 根因（§3.2.1 两套坐标系）：容器先收 R-md 内 padding，**滑块与两个
                // weight(1f) tab 共用同一坐标**——BoxWithConstraints 的 maxWidth 就是内层坐标系，
                // cellW = maxWidth/2 = 每个 tab 的分格，滑块 x 只有 0 / cellW 两档 →「注册」必在正中。
                // D1（真机 R2 处置=直接删除）：原 §2.3 a 方案的 shadow(shape, clip = true) 两处
                // （容器 + 滑块）整块移除——只保留 clip 圆角裁剪，胶囊/滑块不再投影。
                BoxWithConstraints(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(SchedulesyncDefaults.Radius.Md))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(SchedulesyncDefaults.Space.Xs),   // §3.2.1 内 padding 4dp
                ) {
                    val cellW = maxWidth / 2
                    val progress by animateFloatAsState(
                        targetValue = if (register) 1f else 0f,
                        animationSpec = Motion.TabMorph,
                        label = "loginTabMorph",
                    )
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .offset { IntOffset((progress * cellW.toPx()).roundToInt(), 0) }
                                .width(cellW)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(SchedulesyncDefaults.Radius.Md - SchedulesyncDefaults.Space.Xs))
                                .background(MaterialTheme.colorScheme.surface)
                                .testTag("loginTabSlider"),
                        )
                        Row(Modifier.fillMaxSize()) {
                            LoginTab(label = "登录", selected = !register, modifier = Modifier.weight(1f)) {
                                // D5②：仅真正切换时响（重复点选当前页签不响，P29 同口径）
                                if (register) state.hapticSink(HapticLevel.LIGHT)
                                register = false
                                userError = null; passError = null; formError = null
                                confirmError = null   // D3：错误随分支切换一并复位
                            }
                            LoginTab(label = "注册", selected = register, modifier = Modifier.weight(1f)) {
                                if (!register) state.hapticSink(HapticLevel.LIGHT)
                                register = true
                                userError = null; passError = null; formError = null
                                confirmError = null
                            }
                        }
                    }
                }

                // 用户名：输入即滤非法字符；失焦/输入即校验（§3.2.4 动态校验，行内 bodySmall + error）
                OutlinedTextField(
                    value = username,
                    onValueChange = { v ->
                        username = normalizeUsername(v)
                        userError = liveUsernameError(username)   // 输入即校验：改对即清除
                    },
                    label = { Text("用户名") },
                    singleLine = true,
                    isError = userError != null,
                    supportingText = userError?.let { msg ->
                        {
                            Text(
                                msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusEvent { f ->
                            if (!f.isFocused) userError = liveUsernameError(username)   // 失焦即校验
                        },
                )

                // 密码：≥6，注册态提示
                OutlinedTextField(
                    value = password,
                    onValueChange = { v ->
                        password = v
                        passError = livePasswordError(v)   // 输入即校验
                        // D3：密码改动 → 已填的确认框同步重判（改对即清除，与行内校验同款）
                        if (register) confirmError = liveConfirmError(v, confirm)
                        if (formError != null) formError = null
                    },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = passError != null,
                    supportingText = when {
                        passError != null -> ({
                            Text(
                                passError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        })
                        register -> ({ Text("至少 6 位", style = MaterialTheme.typography.bodySmall) })
                        else -> null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusEvent { f ->
                            if (!f.isFocused) passError = livePasswordError(password)   // 失焦即校验
                        },
                )

                // 注册态多两栏：确认密码（D3）+ 昵称（可空）
                if (register) {
                    // D3：确认密码——随 register 分支渲染（切回登录即消失），密码框正下方
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { v ->
                            confirm = v
                            confirmError = liveConfirmError(password, v)   // 输入即校验
                            if (formError != null) formError = null
                        },
                        label = { Text("确认密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = confirmError != null,
                        supportingText = confirmError?.let { msg ->
                            {
                                Text(
                                    msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusEvent { f ->
                                if (!f.isFocused) confirmError = liveConfirmError(password, confirm)   // 失焦即校验
                            },
                    )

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

                // §3.2.5 M8 按下态（终审裁定归终审修复波）：与 TabBar 同款三件——interactionSource +
                // tween(100, easeOutApple) + 8% 底色叠加（onSurface 叠上按钮底，tabPressedOverlay 同值）
                val submitInteraction = remember { MutableInteractionSource() }
                val submitPressed by submitInteraction.collectIsPressedAsState()
                val submitPressT by animateFloatAsState(
                    targetValue = if (submitPressed == true) 1f else 0f,
                    animationSpec = tween(100, easing = Motion.easeOutApple()),
                    label = "submitPress",
                )
                // D5①：提交（登录/注册）按下给 LIGHT——与 M8 按下态同一时机（pressed 置真即响）；
                // 结果回调里的 SUCCESS 仍是成功链唯一一发，按下 LIGHT 与结果 SUCCESS 分属两个事件。
                LaunchedEffect(submitPressed) {
                    if (submitPressed == true) state.hapticSink(HapticLevel.LIGHT)
                }
                Button(
                    onClick = {
                        val uErr = if (UsernameRegex.matches(username)) null else "3-32 位，小写字母/数字/下划线"
                        val pErr = if (password.length >= 6) null else "密码至少 6 位"
                        // D3 提交态严格校验：注册时两次不一致即拦截（登录态不看确认框）
                        val cErr = if (register && confirm != password) ConfirmMismatchMsg else null
                        userError = uErr
                        passError = pErr
                        confirmError = cErr
                        if (uErr != null || pErr != null || cErr != null) {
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
                                // D2：bad_request/400 透传服务端 message，不再谎报网络异常
                                formError = loginErrorText(e.code, e.message, e.status)
                            } catch (_: Exception) {
                                formError = loginErrorText(null)   // 离线/传输失败（IOException 走原文案）
                            } finally {
                                loading = false
                            }
                        }
                    },
                    enabled = !loading,
                    interactionSource = submitInteraction,
                    colors = ButtonDefaults.buttonColors(
                        // 按下 = 底色向 onSurface 叠 TabPressAlpha(8%)；未按下 pressT=0 → 恒等于 primary
                        containerColor = lerp(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.onSurface,
                            TabPressAlpha * submitPressT,
                        ),
                    ),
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
            // 终审预授权：未选中标签 alpha=0.55「透明度碰运气」→ onSurfaceVariant token
            // （scheme 内 = tokens.textSecondary，实测 bgCard 5.23/6.61、bgCell 4.69/5.42 ≥4.5）
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
