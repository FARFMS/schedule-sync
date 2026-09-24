package com.schedulesync.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.network.ApiException
import com.schedulesync.app.network.ClaimRes
import com.schedulesync.app.network.PairApi
import com.schedulesync.app.ui.AppState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 配对控制器（Produces，Task 11 消费）：invite 幂等（简报括注——直接透传服务端码，
 * 不自建本地码状态），claim 归 Result（结构化取消透传，P24 同口径）。
 */
class PairingController(private val api: PairApi) {
    suspend fun loadCode(): String = api.invite().code

    suspend fun claim(code: String): Result<ClaimRes> = try {
        Result.success(api.claim(code))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/**
 * 配对页（Overlay.Pairing 真实现，spec 配对邀请码方案）：invite 大码显示 + claim 输入
 * （6-8 位大写归一 .uppercase()）→ 成功 haptic(SUCCESS) + close + refresh；
 * 409/404 显示服务端 message。controller/onRefresh 由 Task 11 注入，null=可空占位。
 */
@Composable
fun PairingOverlay(
    state: AppState,
    controller: PairingController? = null,
    onRefresh: (suspend () -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var inviteCode by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        inviteCode = try {
            c.loadCode()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null   // 离线/失败：大码区留「—」，claim 输入仍可用
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("配对", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { state.close() }) { Text("取消") }
        }

        // invite 大码显示
        Text(
            inviteCode ?: "—",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 24.dp),
        )

        // claim 输入：6-8 位大写归一
        OutlinedTextField(
            value = input,
            onValueChange = { v -> input = v.uppercase().take(8); error = null },
            label = { Text("输入邀请码") },
            singleLine = true,
            isError = error != null,
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        )

        Button(
            onClick = {
                scope.launch {
                    val c = controller ?: return@launch
                    val r = c.claim(input)
                    if (r.isSuccess) {
                        state.hapticSink(HapticLevel.SUCCESS)
                        state.close()
                        onRefresh?.invoke()
                    } else {
                        val e = r.exceptionOrNull()
                        if (e is ApiException && (e.status == 409 || e.status == 404)) error = e.message
                    }
                }
            },
            enabled = controller != null && input.length >= 6,
            modifier = Modifier.padding(top = 16.dp),
        ) { Text("绑定") }

        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
