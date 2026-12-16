package com.phoneuse.ui.settings

import com.phoneuse.understand.UnderstandScheduler
import com.phoneuse.understand.UnderstandText
import com.phoneuse.i18n.tr
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import com.phoneuse.app.FontSize
import com.phoneuse.app.QuietHours
import com.phoneuse.app.UnfoldedLayout
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.BuildConfig
import com.phoneuse.agent.AnswerLength
import com.phoneuse.agent.Personalization
import com.phoneuse.app.AppGraph
import com.phoneuse.app.AuthMode
import com.phoneuse.app.ReasoningEffort
import com.phoneuse.app.ModelProfile
import com.phoneuse.app.ModelProviders
import com.phoneuse.app.ModelSlot
import com.phoneuse.model.ChatCompletionsClient
import com.phoneuse.model.InputItem
import com.phoneuse.model.ModelOptions
import com.phoneuse.model.ToolSpec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.phoneuse.app.SettingsStore
import com.phoneuse.app.ThemeMode
import com.phoneuse.ui.chat.DeleteDialog
import com.phoneuse.ui.chat.EFFORT_OPTIONS
import com.phoneuse.ui.chat.FAST_MODE_LABEL
import com.phoneuse.ui.chat.REASONING_EFFORT_LABEL
import com.phoneuse.ui.chat.modelDisplayName
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.PlexSans
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.PuRadio
import com.phoneuse.ui.theme.PuSwitch
import com.phoneuse.ui.theme.Segmented
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Who the app talks to the model as. */
data class AccountInfo(
    val mode: AuthMode = AuthMode.CHATGPT,
    val chatGptSignedIn: Boolean = false,
    val email: String? = null,
    val hasApiKey: Boolean = false,
    /** The sign-in was granted the ChatGPT plan's scope; without it it is only an identity. */
    val planEnabled: Boolean = false,
    /** [AuthMode.COMPATIBLE]'s saved server; empty when none. */
    val compatibleBaseUrl: String = "",
    /** A model is chosen (or the server's one listed model is used); a compatible server has no default. */
    val hasModel: Boolean = true,
) {
    /** The drawer's line under 설정. */
    val summary: String
        get() = when (mode) {
            AuthMode.CHATGPT -> if (chatGptSignedIn) tr("Signed in to ChatGPT", "ChatGPT 로그인됨") + (email?.let { " · $it" } ?: "") else tr("Sign-in needed", "로그인이 필요해요")
            AuthMode.API_KEY -> if (hasApiKey) tr("Using API key", "API 키 사용 중") else tr("Enter an API key", "API 키를 넣어 주세요")
            AuthMode.CLAUDE, AuthMode.GROK, AuthMode.GEMINI -> ModelProviders.label(mode) + " · " +
                if (hasApiKey) tr("Using API key", "API 키 사용 중") else tr("Enter an API key", "API 키를 넣어 주세요")
            AuthMode.COMPATIBLE -> ModelProviders.label(mode) + " · " + when {
                compatibleBaseUrl.isBlank() -> tr("Enter the server address", "서버 주소를 넣어 주세요")
                !hasModel -> tr("Choose a model", "모델을 골라 주세요")
                else -> com.phoneuse.app.CompatibleEndpoints.displayHost(compatibleBaseUrl)
            }
        }
}

val THEME_OPTIONS get() = listOf(ThemeMode.SYSTEM to tr("Follow system", "시스템 따라"), ThemeMode.LIGHT to tr("Light", "라이트"), ThemeMode.DARK to tr("Dark", "다크"))

/**
 * The Settings board, limited to what works today: account, AI, phone permissions, phone-control locks,
 * theme, delete all conversations, version. [resumeTick] changes whenever the activity resumes, so
 * permission states are re-read after returning from system settings.
 */
@Composable
fun SettingsScreen(
    settings: SettingsStore,
    http: OkHttpClient,
    account: AccountInfo,
    model: String,
    fast: Boolean,
    effort: ReasoningEffort,
    theme: ThemeMode,
    resumeTick: Int,
    webSearch: Boolean,
    memory: MemorySettings,
    onAccountChanged: () -> Unit,
    onOpenModelSheet: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenMemory: () -> Unit,
    /** Wipes everything; returns the line to show (what failed, if anything). */
    onDeleteAll: suspend () -> String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Board Connectors; [connectorsSummary] is its sub line (what is connected). */
    onOpenConnectors: () -> Unit = {},
    connectorsSummary: String = "",
    /** Board Digest (알림 요약). */
    onOpenDigest: () -> Unit = {},
    /** Board NudgeSettings (알아서 챙기기). */
    onOpenNudges: () -> Unit = {},
    /** "대화 내보내기": writes the JSON to Downloads and returns the file name; throws when it could not. */
    onExport: suspend () -> String = { error("export unavailable") },
    /** How many conversations a retention of this many days would delete right now (asked before shortening). */
    countExpired: suspend (Int) -> Int = { 0 },
) {
    val c = pu
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permissions by remember { mutableStateOf(Permissions.check(context)) }
    LaunchedEffect(resumeTick) { permissions = Permissions.check(context) }
    var themeDialog by remember { mutableStateOf(false) }
    var deleteAllDialog by remember { mutableStateOf(false) }
    var userDialog by remember { mutableStateOf(false) }
    var choice by rememberSaveable { mutableStateOf<Choice?>(null) }
    var permissionsOpen by rememberSaveable { mutableStateOf(false) }
    var licensesOpen by rememberSaveable { mutableStateOf(false) }
    var apiSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var vaultOpen by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    // A shorter retention that would delete conversations at once: (days, how many) until confirmed.
    var shorten by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val modelAuto by settings.modelAuto.collectAsState(true)
    val retention by settings.retentionDays.collectAsState(0)
    val permissionMode by settings.permissionMode.collectAsState(com.phoneuse.risk.PermissionMode.CONSERVATIVE)
    val customAsk by settings.customAsk.collectAsState(emptySet())
    val understand by settings.understandNotifications.collectAsState(true)
    val assistAction by settings.assistAction.collectAsState(SettingsStore.DEFAULT_ASSIST_ACTION)
    val summaryMinute by settings.summaryMinute.collectAsState(SettingsStore.DEFAULT_SUMMARY_MINUTE)
    val quiet by settings.quietHours.collectAsState(QuietHours())
    val fontSize by settings.fontSize.collectAsState(FontSize.DEFAULT)
    val unfolded by settings.unfoldedLayout.collectAsState(UnfoldedLayout.SIDE_BY_SIDE)
    val voice by settings.voiceLanguage.collectAsState(SettingsStore.DEFAULT_VOICE_LANGUAGE)
    val dictationWait by settings.dictationWaitSeconds.collectAsState(SettingsStore.DEFAULT_DICTATION_WAIT_SECONDS)
    val readAloud by settings.readAloud.collectAsState(false)
    val surfaceOn by settings.mcpSurface.collectAsState(true)
    val mcpToken by settings.mcpToken.collectAsState("")
    LaunchedEffect(surfaceOn) { if (surfaceOn) settings.ensureMcpToken() }

    if (permissionsOpen) {
        BackHandler { permissionsOpen = false }
        PermissionsPage(
            permissions, settings, scope, account, permissionMode, customAsk, understand,
            onBack = { permissionsOpen = false }, modifier = modifier,
        )
        return
    }
    if (licensesOpen) {
        BackHandler { licensesOpen = false }
        LicensesPage(onBack = { licensesOpen = false }, modifier = modifier)
        return
    }
    if (apiSettingsOpen) {
        BackHandler { apiSettingsOpen = false }
        ApiSettingsPage(settings, http, account, scope, onAccountChanged, onOpenUsage, onBack = { apiSettingsOpen = false }, modifier = modifier)
        return
    }
    if (vaultOpen) {
        BackHandler { vaultOpen = false }
        VaultPage(AppGraph.vault, scope, onBack = { vaultOpen = false }, modifier = modifier)
        return
    }

    Column(
        modifier
            .fillMaxSize()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom)),
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, tr("Back", "뒤로"), onBack)
            Text(tr("Settings", "설정"), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text)
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 6.dp, bottom = 24.dp),
        ) {
            Section(tr("Connection", "연결"))
            ConnectionTop(settings, account, scope, onAccountChanged) { apiSettingsOpen = true }
            Group {
                // An OpenAI-compatible server has no default to follow: until one is picked there is nothing to show.
                val modelValue = when {
                    model.isBlank() -> tr("Choose", "골라 주세요")
                    modelAuto && account.mode != AuthMode.COMPATIBLE -> tr("Auto · ", "자동 · ") + modelDisplayName(model)
                    else -> modelDisplayName(model)
                }
                ValueRow(tr("Default model", "기본 모델"), modelValue, onClick = onOpenModelSheet, first = true)
                if (ModelProviders.supportsFast(account.mode)) SwitchRow(FAST_MODE_LABEL, tr("Faster answers, uses your plan or credits faster", "답이 빨라지고 요금제나 크레딧을 더 빨리 써요"), fast) { v -> scope.launch { settings.setFastMode(v) } }
                ValueRow(REASONING_EFFORT_LABEL, EFFORT_OPTIONS.first { it.first == effort }.second, onClick = onOpenModelSheet)
                SubRow(tr("Connectors", "커넥터"), connectorsSummary.ifEmpty { tr("Google, Notion, MCP servers", "Google, Notion, MCP 서버") }, onClick = onOpenConnectors)
                ValueRow(tr("Usage", "사용량"), "›", onClick = onOpenUsage)
            }

            Section(tr("Permissions and checks", "권한과 확인"))
            Group {
                val missing = permissions.count { !it.granted }
                ValueRow(
                    tr("Permissions", "권한"),
                    if (missing == 0) tr("All allowed", "모두 허용") else tr("$missing needed", "${missing}개 필요"),
                    onClick = { permissionsOpen = true },
                    sub = tr("Phone permissions and permission mode", "폰 권한과 권한 모드"),
                    dot = if (missing == 0) c.success else c.accentText,
                    first = true,
                )
                SwitchRow(
                    tr("Outside agent access", "외부 에이전트 연결"),
                    tr("Lets outside agents use five phone tools over a local connection with the MCP token", "바깥 에이전트가 MCP 토큰으로 폰 도구 다섯을 이 폰 안의 주소로 쓰게 해요"),
                    surfaceOn,
                ) { v -> scope.launch { settings.setMcpSurface(v) } }
                if (surfaceOn) {
                    ValueRow(
                        tr("MCP token", "MCP 토큰"),
                        if (mcpToken.isBlank()) "…" else mcpToken.take(8) + "…",
                        onClick = {
                            if (mcpToken.isNotBlank()) {
                                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("MCP token", mcpToken))
                                Toast.makeText(context, tr("Copied the MCP token", "MCP 토큰을 복사했어요"), Toast.LENGTH_SHORT).show()
                            }
                        },
                        sub = tr("External agents must send it as Authorization: Bearer", "바깥 에이전트는 Authorization: Bearer로 이 토큰을 보내야 해요"),
                    )
                }
            }

            Section(tr("User", "사용자"))
            Group {
                SubRow(
                    tr("User", "사용자"),
                    listOf(styleSummary(memory.personalization), memory.personalization.about.trim())
                        .filter { it.isNotEmpty() }
                        .joinToString(" · "),
                    onClick = { userDialog = true },
                    first = true,
                )
            }

            Section(tr("Memory", "메모리"))
            Group {
                SubRow(
                    tr("Manage memory", "메모리 관리"),
                    if (memory.enabled) tr("${memory.count} things remembered", "기억하고 있는 것 ${memory.count}개") else tr("Off · ${memory.count} things remembered", "꺼짐 · 기억하고 있는 것 ${memory.count}개"),
                    onClick = onOpenMemory,
                    first = true,
                )
                SubRow(
                    tr("Secret vault", "민감정보 금고"),
                    tr("Addresses and cards kept encrypted; the AI only knows their labels", "주소·카드 등을 암호화해 보관 · AI는 이름표만 알아요"),
                    onClick = { vaultOpen = true },
                )
            }

            Section(tr("Behavior", "동작"))
            Group {
                ValueRow(tr("Press and hold side button", "측면 버튼 길게 누르기"), label(ASSIST_LABELS, assistAction), onClick = { choice = Choice.ASSIST }, first = true)
                ValueRow(tr("Speak by voice", "음성으로 말하기"), label(VOICE_LABELS, voice), onClick = { choice = Choice.VOICE })
                ValueRow(tr("Dictation wait time", "받아쓰기 대기 시간"), label(DICTATION_WAIT_LABELS, dictationWait), onClick = { choice = Choice.DICTATION_WAIT })
                SwitchRow(tr("Read answers aloud", "답 소리 내어 읽기"), tr("Reads the answer when a task finishes", "작업이 끝나면 답을 읽어 줘요"), readAloud) { v -> scope.launch { settings.setReadAloud(v) } }
            }

            Section(tr("Screen", "화면"))
            Group {
                ValueRow(tr("Theme", "테마"), THEME_OPTIONS.first { it.first == theme }.second, onClick = { themeDialog = true }, first = true)
                ValueRow(tr("Text size", "글자 크기"), label(FONT_LABELS, fontSize), onClick = { choice = Choice.FONT })
                ValueRow(tr("On the unfolded screen", "펼친 화면에서"), label(UNFOLDED_LABELS, unfolded), onClick = { choice = Choice.UNFOLDED })
            }

            Section(tr("Notifications", "알림"))
            Group {
                SubRow(tr("Notification summary", "알림 요약"), tr("Sorts incoming notifications into replies, money and parcels", "받은 알림을 답장 필요 · 돈 · 택배로 묶어 봐요"), onClick = onOpenDigest, first = true)
                SubRow(tr("Proactive help", "알아서 챙기기"), tr("Tells you before you ask · briefing, leaving, replies, anniversaries", "물어보기 전에 먼저 알려줘요 · 브리핑, 출발, 답장, 기념일"), onClick = onOpenNudges)
                ValueRow(tr("Daily summary", "오늘 요약 받기"), summaryLabel(summaryMinute), onClick = { choice = Choice.SUMMARY }, mono = summaryMinute >= 0)
                ValueRow(tr("Quiet hours", "방해하지 않는 시간"), quietLabel(quiet), onClick = { choice = Choice.QUIET }, mono = quiet.on)
            }

            Section(tr("Chat", "대화"))
            Group {
                ValueRow(tr("Keep chat history", "대화 기록 보관"), label(RETENTION_LABELS, retention), onClick = { choice = Choice.RETENTION }, first = true)
            }

            Section(tr("About and your data", "정보와 내 데이터"))
            Group {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("Version", "버전"), Modifier.weight(1f), fontSize = 15.sp, color = c.text)
                    Text(BuildConfig.VERSION_NAME, style = MonoStyle, fontSize = 13.5.sp, color = c.textSub)
                }
                SubRow(tr("Open-source licenses", "오픈소스 라이선스"), tr("Libraries bundled in this app", "이 앱에 들어 있는 라이브러리"), onClick = { licensesOpen = true })
                RowDivider(false)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(role = Role.Button, enabled = !exporting) {
                            exporting = true
                            scope.launch {
                                val message = try {
                                    tr("Saved to Downloads · ${onExport()}", "다운로드 폴더에 저장했어요 · ${onExport()}")
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    tr("Couldn't export", "내보내지 못했어요")
                                } finally {
                                    exporting = false
                                }
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("Export chats", "대화 내보내기"), Modifier.weight(1f), fontSize = 15.sp, color = c.text)
                    Text(if (exporting) tr("Saving…", "저장 중…") else "JSON ›", fontSize = 13.5.sp, color = c.textSub)
                }
                RowDivider(false)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(role = Role.Button) { deleteAllDialog = true }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("Delete all chats and memory", "모든 대화와 기억 삭제"), fontSize = 15.sp, color = c.danger)
                }
            }
        }
    }

    if (themeDialog) {
        AlertDialog(
            onDismissRequest = { themeDialog = false },
            containerColor = c.surface,
            shape = RoundedCornerShape(16.dp),
            title = { Text(tr("Theme", "테마"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
            text = {
                Column {
                    for ((mode, label) in THEME_OPTIONS) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(selected = mode == theme, role = Role.RadioButton) {
                                    scope.launch { settings.setThemeMode(mode) }
                                    themeDialog = false
                                }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PuRadio(mode == theme)
                            Spacer(Modifier.width(12.dp))
                            Text(label, fontSize = 15.sp, color = c.text)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { themeDialog = false }) { Text(tr("Close", "닫기"), color = c.text) }
            },
        )
    }
    choice?.let { open ->
        val close = { choice = null }
        when (open) {
            Choice.RETENTION -> ChoiceDialog(
                tr("Keep chat history", "대화 기록 보관"), RETENTION_LABELS, retention, close,
                note = tr("Chats older than this, counted from the last message, are cleared every day. Deleted chats can't be restored.", "마지막 대화 뒤로 이 기간이 지난 대화는 매일 정리돼요. 지운 대화는 되돌릴 수 없어요."),
            ) { v ->
                scope.launch {
                    val shorter = v > 0 && (retention <= 0 || v < retention)
                    val count = if (shorter) countExpired(v) else 0
                    if (count > 0) shorten = v to count else settings.setRetentionDays(v)
                }
            }
            Choice.ASSIST -> ChoiceDialog(
                tr("Press and hold side button", "측면 버튼 길게 누르기"), ASSIST_LABELS, assistAction, close,
                note = tr("‘Ideas for this screen’ sends the text on screen to a light model, which suggests things to do. Nothing happens before you press.", "‘이 화면으로 할 일’은 지금 화면의 글자를 가벼운 모델에 보내 할 만한 일을 골라 줘요. 누르기 전에는 아무것도 하지 않아요."),
            ) { v -> scope.launch { settings.setAssistAction(v) } }
            Choice.SUMMARY -> ChoiceDialog(
                tr("Daily summary", "오늘 요약 받기"), SUMMARY_OPTIONS.map { it to summaryLabel(it) }, summaryMinute, close,
                note = tr("Counts the day's notifications as replies, money and parcels.", "하루 동안 온 알림을 답장 필요 · 돈 · 택배로 세어 알려줘요."),
            ) { v -> scope.launch { settings.setSummaryMinute(v) } }
            Choice.QUIET -> ChoiceDialog(
                tr("Quiet hours", "방해하지 않는 시간"), QUIET_OPTIONS.map { it to quietLabel(it) }, if (quiet.on) quiet else QUIET_OPTIONS.first(), close,
                note = tr("During this time, this app's notifications arrive without sound or vibration.", "이 시간에는 이 앱 알림이 소리와 진동 없이 와요."),
            ) { v -> scope.launch { settings.setQuietHours(v) } }
            Choice.FONT -> ChoiceDialog(tr("Text size", "글자 크기"), FONT_LABELS, fontSize, close) { v -> scope.launch { settings.setFontSize(v) } }
            Choice.UNFOLDED -> ChoiceDialog(tr("On the unfolded screen", "펼친 화면에서"), UNFOLDED_LABELS, unfolded, close) { v -> scope.launch { settings.setUnfoldedLayout(v) } }
            Choice.VOICE -> ChoiceDialog(tr("Speak by voice", "음성으로 말하기"), VOICE_LABELS, voice, close) { v -> scope.launch { settings.setVoiceLanguage(v) } }
            Choice.DICTATION_WAIT -> ChoiceDialog(
                tr("Dictation wait time", "받아쓰기 대기 시간"), DICTATION_WAIT_LABELS, dictationWait, close,
                note = tr("How long the mic waits for your first word. In the chat box and the floating panel it also waits this long through a pause.", "마이크가 첫마디를 기다리는 시간이에요. 채팅 입력창과 플로팅 패널에서는 말하다 멈췄을 때도 이만큼 기다려요."),
            ) { seconds -> scope.launch { settings.setDictationWaitSeconds(seconds) } }
        }
    }
    shorten?.let { (days, count) ->
        AlertDialog(
            onDismissRequest = { shorten = null },
            containerColor = c.surface,
            shape = RoundedCornerShape(16.dp),
            title = { Text(tr("Delete $count chats?", "대화 ${count}개를 지울까요?"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
            text = {
                Text(
                    tr("Shortening the retention to ‘${label(RETENTION_LABELS, days)}’ deletes $count older chats right away. This can't be undone.", "보관 기간을 ‘${label(RETENTION_LABELS, days)}’로 줄이면 그보다 오래된 대화 ${count}개가 바로 지워져요. 되돌릴 수 없어요."),
                    fontSize = 14.sp, lineHeight = 20.sp, color = c.textSub,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    shorten = null
                    scope.launch { settings.setRetentionDays(days) }
                }) { Text(tr("Delete and change", "지우고 바꾸기"), color = c.danger, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
            },
            dismissButton = {
                TextButton(onClick = { shorten = null }) { Text(tr("Cancel", "취소"), color = c.text, fontSize = 15.sp) }
            },
        )
    }
    if (deleteAllDialog) {
        DeleteDialog(
            title = tr("Delete all chats and memory?", "모든 대화와 기억을 지울까요?"),
            body = tr("Saved chats and messages, memories, app tips, 'About me', notification history, routines and usage will all be deleted. ", "저장된 대화와 메시지, 기억, 앱 조작 요령, '나에 대해', 알림 기록, 루틴과 사용량이 전부 지워져요. ") +
                tr("This can't be undone. Sign-ins for connected services stay (you can disconnect them on the Connections screen).", "되돌릴 수 없어요. 연결한 서비스의 로그인은 남아요(연결 화면에서 끊을 수 있어요)."),
            confirm = tr("Delete all", "모두 삭제"),
            onConfirm = {
                deleteAllDialog = false
                scope.launch {
                    val line = onDeleteAll()
                    Toast.makeText(context, line, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { deleteAllDialog = false },
        )
    }
    if (userDialog) {
        UserDialog(memory.personalization, onSave = { p -> scope.launch { settings.setPersonalization(p) } }, onDismiss = { userDialog = false })
    }
}

/** What the settings screen shows and changes about memory and personalization. */
data class MemorySettings(
    val enabled: Boolean = true,
    val autoRemember: Boolean = true,
    val count: Int = 0,
    val personalization: Personalization = Personalization(),
)

/** Board Settings' sub line, e.g. "‘지민님’ · 존댓말 · 짧게". */
fun styleSummary(p: Personalization): String =
    listOfNotNull(
        p.callName.trim().takeIf { it.isNotEmpty() }?.let { "‘$it’" },
        if (p.polite) tr("Formal", "존댓말") else tr("Casual", "반말"),
        p.length.label,
    ).joinToString(" · ")

@Composable
private fun SubRow(title: String, sub: String, onClick: () -> Unit, first: Boolean = false) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            Text(sub, fontSize = 12.5.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text("›", fontSize = 13.5.sp, color = c.textSub)
    }
}

@Composable
private fun DialogField(value: String, onChange: (String) -> Unit, placeholder: String, minHeight: Dp, singleLine: Boolean, label: String) {
    val c = pu
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .border(1.dp, c.inputBorder, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub)
        BasicTextField(
            value,
            onChange,
            singleLine = singleLine,
            textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, lineHeight = 22.sp, color = c.text),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Composable
private fun UserDialog(initial: Personalization, onSave: (Personalization) -> Unit, onDismiss: () -> Unit) {
    val c = pu
    var name by rememberSaveable { mutableStateOf(initial.callName) }
    var polite by rememberSaveable { mutableStateOf(initial.polite) }
    var length by rememberSaveable { mutableStateOf(initial.length) }
    var about by rememberSaveable { mutableStateOf(initial.about) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(tr("User", "사용자"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(tr("Name to call you", "부를 이름"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                DialogField(name, { name = it.take(30) }, tr("e.g. Alex", "예: 지민님"), 48.dp, singleLine = true, label = tr("Name to call you", "부를 이름"))
                Text(tr("Tone", "말투"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                Segmented(listOf(true to tr("Formal", "존댓말"), false to tr("Casual", "반말")), polite, { polite = it })
                Text(tr("Answer length", "답 길이"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                Segmented(AnswerLength.entries.map { it to it.label }, length, { length = it })
                Text(tr("About you", "나에 대해"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                Text(tr("Always used when answering. Write only what you want me to know, like your job, where you live or your interests.", "답할 때 늘 참고해요. 직업, 사는 곳, 관심사처럼 알려주고 싶은 것만 써 주세요."), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                DialogField(
                    about,
                    { about = it.take(Personalization.ABOUT_MAX) },
                    tr("e.g. I work as a developer in Seattle. I hike on weekends.", "예: 판교에서 개발자로 일해요. 주말엔 등산을 다녀요."),
                    140.dp,
                    singleLine = false,
                    label = tr("About you", "나에 대해"),
                )
                Text(
                    "${about.length} / ${Personalization.ABOUT_MAX}",
                    Modifier.fillMaxWidth(),
                    style = MonoStyle,
                    fontSize = 12.sp,
                    color = c.textSub,
                    textAlign = TextAlign.End,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(initial.copy(callName = name.trim(), polite = polite, length = length, about = about.trim()))
                onDismiss()
            }) { Text(tr("Save", "저장"), color = c.text, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancel", "취소"), color = c.text, fontSize = 15.sp) }
        },
    )
}

/** How a compatible server is named in the UI: its known service name, or its host. */
private fun compatibleServiceLabel(baseUrl: String): String =
    com.phoneuse.app.CompatibleEndpoints.presetFor(baseUrl)?.name
        ?: com.phoneuse.app.CompatibleEndpoints.displayHost(baseUrl)

/**
 * The first row of Connection: main's provider (a picker of the registered APIs only) and its model, with the
 * 편집 button that opens the API settings page ([ApiSettingsPage]).
 */
@Composable
private fun ConnectionTop(
    settings: SettingsStore,
    account: AccountInfo,
    scope: CoroutineScope,
    onAccountChanged: () -> Unit,
    onEdit: () -> Unit,
) {
    val c = pu
    var pickProvider by remember { mutableStateOf(false) }
    val apiKey by settings.providerKey(AuthMode.API_KEY).collectAsState("")
    val claudeKey by settings.providerKey(AuthMode.CLAUDE).collectAsState("")
    val grokKey by settings.providerKey(AuthMode.GROK).collectAsState("")
    val geminiKey by settings.providerKey(AuthMode.GEMINI).collectAsState("")
    val serviceKeys by settings.compatibleServiceKeys.collectAsState(emptyMap())
    val compatibleUrl by settings.compatibleBaseUrl.collectAsState("")
    // Only APIs that actually hold credentials (or are signed in) are offered for main.
    val hosted = com.phoneuse.app.CompatibleEndpoints.PRESETS.filter { it.needsKey }
    val registered = buildList {
        if (account.chatGptSignedIn) add(AuthMode.CHATGPT.name to ModelProviders.label(AuthMode.CHATGPT))
        if (apiKey.isNotBlank()) add(AuthMode.API_KEY.name to ModelProviders.label(AuthMode.API_KEY))
        if (claudeKey.isNotBlank()) add(AuthMode.CLAUDE.name to ModelProviders.label(AuthMode.CLAUDE))
        if (grokKey.isNotBlank()) add(AuthMode.GROK.name to ModelProviders.label(AuthMode.GROK))
        if (geminiKey.isNotBlank()) add(AuthMode.GEMINI.name to ModelProviders.label(AuthMode.GEMINI))
        for (preset in hosted) {
            if (serviceKeys[com.phoneuse.app.CompatibleEndpoints.serviceKey(preset.baseUrl)].orEmpty().isNotBlank()) {
                add("${AuthMode.COMPATIBLE.name}:${preset.baseUrl}" to preset.name)
            }
        }
        // A custom address or a local server in use stays selectable too.
        if (compatibleUrl.isNotBlank() && hosted.none { it.baseUrl == compatibleUrl } &&
            (serviceKeys[com.phoneuse.app.CompatibleEndpoints.serviceKey(compatibleUrl)].orEmpty().isNotBlank() ||
                com.phoneuse.app.CompatibleEndpoints.presetFor(compatibleUrl)?.needsKey == false)
        ) {
            add("${AuthMode.COMPATIBLE.name}:$compatibleUrl" to compatibleServiceLabel(compatibleUrl))
        }
    }
    val currentKey = if (account.mode == AuthMode.COMPATIBLE) "${AuthMode.COMPATIBLE.name}:$compatibleUrl" else account.mode.name
    val providerLabel = registered.firstOrNull { it.first == currentKey }?.second
        ?: if (account.mode == AuthMode.COMPATIBLE) compatibleServiceLabel(compatibleUrl) else ModelProviders.label(account.mode)
    val pick: (String) -> Unit = { key ->
        scope.launch {
            if (key.startsWith("${AuthMode.COMPATIBLE.name}:")) {
                settings.selectCompatibleService(key.removePrefix("${AuthMode.COMPATIBLE.name}:"))
            } else {
                settings.setAuthMode(AuthMode.valueOf(key))
            }
            onAccountChanged()
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                tr("Main", "메인"),
                Modifier.clip(RoundedCornerShape(6.dp)).background(c.sunken).padding(horizontal = 7.dp, vertical = 2.dp),
                fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = c.textSub,
            )
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { pickProvider = true }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(providerLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Text("▾", fontSize = 13.sp, color = c.textSub)
            }
            TextButton(onClick = onEdit) { Text(tr("Edit", "편집"), color = c.text, fontSize = 13.5.sp) }
        }
    }
    if (pickProvider) {
        ChoiceDialog(
            tr("Main API", "메인 API"),
            registered,
            currentKey,
            onDismiss = { pickProvider = false },
            note = if (registered.isEmpty()) tr("No API is registered yet. Save an API key under Edit first.", "등록된 API가 없어요. 편집에서 API 키를 먼저 저장해 주세요.") else null,
        ) { key -> pick(key) }
    }
}

/**
 * API settings: subscriptions first (ChatGPT), then every API provider's key editor ([AccountCard]).
 * Opened from Connection's 편집 button.
 */
@Composable
private fun ApiSettingsPage(
    settings: SettingsStore,
    http: OkHttpClient,
    account: AccountInfo,
    scope: CoroutineScope,
    onAccountChanged: () -> Unit,
    onOpenUsage: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = pu
    Column(
        modifier
            .fillMaxSize()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom)),
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, tr("Back", "뒤로"), onBack)
            Text(tr("API settings", "API 설정"), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text)
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 6.dp, bottom = 24.dp),
        ) {
            AccountCard(settings, http, account, scope = scope, onAccountChanged = onAccountChanged, onOpenUsage = onOpenUsage)
        }
    }
}

@Composable
private fun AccountCard(
    settings: SettingsStore,
    http: OkHttpClient,
    account: AccountInfo,
    scope: CoroutineScope,
    onAccountChanged: () -> Unit,
    onOpenUsage: () -> Unit,
) {
    val c = pu
    val context = LocalContext.current
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var keyText by rememberSaveable { mutableStateOf("") }
    var keySaved by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    var planWelcome by rememberSaveable { mutableStateOf(false) }
    // Which provider's editor is open: "chatgpt", a mode name, or "compat:<baseUrl>".
    val initialOpen = if (account.mode == AuthMode.COMPATIBLE) "compat:${account.compatibleBaseUrl}" else account.mode.name
    var expanded by rememberSaveable { mutableStateOf<String?>(initialOpen) }
    val planStore = remember(settings) { com.phoneuse.auth.SettingsPlanStore(settings) }
    val savedAccounts by androidx.compose.runtime.produceState(emptyList<com.phoneuse.auth.PlanRegistration>(), account, loginJob) {
        // Off the main thread: reading them decrypts with the Keystore.
        value = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { planStore.registrations() } }.getOrDefault(value)
    }
    val apiKey by settings.providerKey(AuthMode.API_KEY).collectAsState("")
    val claudeKey by settings.providerKey(AuthMode.CLAUDE).collectAsState("")
    val grokKey by settings.providerKey(AuthMode.GROK).collectAsState("")
    val geminiKey by settings.providerKey(AuthMode.GEMINI).collectAsState("")
    val serviceKeys by settings.compatibleServiceKeys.collectAsState(emptyMap())
    LaunchedEffect(expanded) {
        keySaved = false
        val target = expanded ?: return@LaunchedEffect
        keyText = when {
            target == "chatgpt" -> ""
            target.startsWith("compat:") -> settings.compatibleServiceKey(target.removePrefix("compat:")).first()
            else -> settings.providerKey(AuthMode.valueOf(target)).first()
        }
    }
    val openUsage = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(com.phoneuse.auth.PlanConfig.MANAGE_USAGE_URL))) }
        Unit
    }
    // [chosen] null registers a new account; [consent] asks the signed-in account for the plan permission again.
    val startSignIn: (com.phoneuse.auth.PlanRegistration?, Boolean) -> Unit = { chosen, consent ->
        error = null
        loginJob = scope.launch {
            try {
                val current = if (consent) planStore.load() else null
                val selected = current?.let { com.phoneuse.auth.PlanRegistration(it.clientId, it.subject, it.email) } ?: chosen
                val signed = com.phoneuse.auth.PlanLogin(http, planStore).login(selected, consent, current?.idToken) { url ->
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (e: ActivityNotFoundException) {
                        // Ends the sign-in now; otherwise it waits for a callback that can't come until the loopback times out.
                        throw com.phoneuse.auth.AuthException(tr("Couldn't open the browser", "브라우저를 열 수 없어요"))
                    }
                }
                // A run that started while the browser was up (a routine) doesn't go on under the new sign-in.
                if (account.chatGptSignedIn) com.phoneuse.app.AppGraph.runner.stop()
                onAccountChanged()
                if (signed.canUsePlan && settings.claimPlanWelcome()) planWelcome = true
                Toast.makeText(context, tr("Signed in", "로그인했어요"), Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: com.phoneuse.auth.AuthException) {
                error = e.message ?: tr("Couldn't sign in. Please try again.", "로그인하지 못했어요. 다시 시도해 주세요.")
            } catch (e: Exception) {
                error = tr("Couldn't sign in. Please try again.", "로그인하지 못했어요. 다시 시도해 주세요.")
            } finally {
                loginJob = null
            }
        }
    }

    if (planWelcome) {
        AlertDialog(
            onDismissRequest = { planWelcome = false },
            containerColor = c.surface,
            shape = RoundedCornerShape(16.dp),
            title = { Text(tr("You're using your ChatGPT plan", "ChatGPT 요금제를 사용하고 있어요"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
            text = {
                Text(
                    tr("Eligible AI requests in this app use your ChatGPT plan. You can manage usage in ChatGPT settings. ", "이 앱의 AI 요청은 ChatGPT 요금제를 사용해요. 사용량은 ChatGPT 설정에서 관리할 수 있어요. ") + backgroundUseNote(),
                    fontSize = 14.sp, lineHeight = 20.sp, color = c.text2,
                )
            },
            confirmButton = { TextButton(onClick = { planWelcome = false }) { Text(tr("Got it", "확인"), color = c.text, fontSize = 15.sp) } },
            dismissButton = { TextButton(onClick = openUsage) { Text(tr("Manage usage", "사용량 관리"), color = c.textSub, fontSize = 15.sp) } },
        )
    }

    val hosted = com.phoneuse.app.CompatibleEndpoints.PRESETS.filter { it.needsKey }
    val nvidia = hosted.firstOrNull { it.baseUrl == "https://integrate.api.nvidia.com/v1/" }
    val otherServices = hosted.filter { it.baseUrl != nvidia?.baseUrl }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Group {
            ProviderRow(
                title = ModelProviders.label(AuthMode.CHATGPT),
                subtitle = if (account.chatGptSignedIn) (account.email ?: tr("Signed in", "로그인됨")) else tr("Sign in needed", "로그인이 필요해요"),
                registered = account.chatGptSignedIn,
                expanded = expanded == "chatgpt",
                first = true,
            ) { expanded = if (expanded == "chatgpt") null else "chatgpt" }
        }
        if (expanded == "chatgpt") Column(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (loginJob != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = c.text, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(tr("Finish signing in in your browser", "브라우저에서 로그인을 마쳐 주세요"), Modifier.weight(1f), fontSize = 14.sp, color = c.text2)
                        PuButton(tr("Cancel", "취소"), { loginJob?.cancel() }, kind = ButtonKind.OUTLINE, height = 40.dp, radius = 12.dp, fontSize = 14)
                    }
                } else if (account.chatGptSignedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("ChatGPT account", "ChatGPT 계정"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.text)
                            Text(account.email ?: tr("Signed in", "로그인됨"), fontSize = 12.5.sp, color = c.textSub)
                            if (account.planEnabled) {
                                Text(
                                    tr("Using ChatGPT plan · Manage usage", "ChatGPT 요금제 사용 중 · 사용량 관리"),
                                    Modifier.clickable { openUsage() },
                                    fontSize = 12.5.sp, color = c.textSub, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                                )
                            }
                            Text(
                                tr("Use a different account", "다른 계정 사용"),
                                Modifier
                                    .clickable(enabled = !signingOut, role = Role.Button) {
                                        // Like Sign out, a run holding this sign-in stops. The sign-in itself stays
                                        // until the new one is done, and if that fails or is cancelled (PlanLogin).
                                        com.phoneuse.app.AppGraph.runner.stop()
                                        startSignIn(null, false)
                                    }
                                    .padding(vertical = 6.dp),
                                fontSize = 12.5.sp, color = c.textSub, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                            )
                        }
                        PuButton(tr("Sign out", "로그아웃"), {
                            signingOut = true
                            // Not tied to this screen: the revocation ends in bounded time and its outcome must reach the user.
                            scope.launch(NonCancellable) {
                                // A run still holding the old sign-in stops; its refresh no longer saves back
                                // over an emptied store either (PlanAuth).
                                com.phoneuse.app.AppGraph.runner.stop()
                                // The account's registration stays, so signing in again does not register it again.
                                val confirmed = com.phoneuse.auth.PlanAuth(planStore, com.phoneuse.auth.PlanTokenClient(http)).signOut()
                                signingOut = false
                                onAccountChanged()
                                if (!confirmed) {
                                    val notice = tr(
                                        "Signed out on this phone, but OpenAI didn't confirm it ended the session. You can disconnect the app in ChatGPT Settings.",
                                        "이 폰에서는 로그아웃했지만 OpenAI에서 세션 종료를 확인하지 못했어요. ChatGPT 설정에서 앱 연결을 해제할 수 있어요.",
                                    )
                                    error = notice
                                    Toast.makeText(context, notice, Toast.LENGTH_LONG).show()
                                }
                            }
                        }, kind = ButtonKind.OUTLINE, height = 40.dp, radius = 12.dp, enabled = !signingOut, loading = signingOut, fontSize = 14)
                    }
                    if (!account.planEnabled) {
                        // Declined or not granted: the sign-in stays, and the choice is this or an API key above.
                        Text(
                            tr("ChatGPT plan use isn't allowed for this sign-in. Allow it, or choose an API key above.", "이 로그인은 ChatGPT 요금제 사용이 허용되지 않았어요. 허용하거나 위에서 API 키를 선택해 주세요."),
                            fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
                        )
                        PuButton(tr("Allow ChatGPT plan use", "ChatGPT 요금제 사용 허용"), { startSignIn(null, true) }, Modifier.fillMaxWidth(), enabled = !signingOut)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("ChatGPT account", "ChatGPT 계정"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.text)
                        Text(tr("Use your ChatGPT plan: the AI requests of this app use the usage included in your ChatGPT plan, managed in ChatGPT settings. You sign in in the browser.", "ChatGPT 요금제 사용: 이 앱의 AI 요청은 ChatGPT 요금제에 포함된 사용량을 쓰고, ChatGPT 설정에서 관리해요. 브라우저에서 로그인해요.") + " " + backgroundUseNote(), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                    }
                    // A saved account signs in under its own registration; any other account registers its own.
                    for (saved in savedAccounts) {
                        PuButton(tr("Continue with ChatGPT", "ChatGPT로 계속하기") + " · " + saved.label(savedAccounts), { startSignIn(saved, false) }, Modifier.fillMaxWidth())
                    }
                    if (savedAccounts.isEmpty()) {
                        PuButton(tr("Continue with ChatGPT", "ChatGPT로 계속하기"), { startSignIn(null, false) }, Modifier.fillMaxWidth())
                    } else {
                        PuButton(tr("Use a different ChatGPT account", "다른 ChatGPT 계정 사용"), { startSignIn(null, false) }, Modifier.fillMaxWidth(), kind = ButtonKind.OUTLINE)
                    }
                    // The consent page says this for every app registered through the open-source flow.
                    Text(
                        tr("This app registers itself with OpenAI the first time you sign in, so OpenAI's consent page may say it hasn't verified this app. Continue only if you trust it.", "이 앱은 처음 로그인할 때 OpenAI에 직접 등록해서, OpenAI 동의 화면에 이 앱이 검증되지 않았다고 나올 수 있어요. 믿을 수 있는 경우에만 계속해 주세요."),
                        fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
                    )
                }
                error?.let { Text(it, fontSize = 12.5.sp, color = c.danger) }
            }
        Group {
            val builtIns = listOf(
                AuthMode.API_KEY to apiKey,
                AuthMode.CLAUDE to claudeKey,
                AuthMode.GROK to grokKey,
                AuthMode.GEMINI to geminiKey,
            )
            for ((mode, key) in builtIns) {
                ProviderRow(
                    title = ModelProviders.label(mode),
                    subtitle = if (key.isNotBlank()) tr("Registered", "등록됨") else tr("Not registered", "미등록"),
                    registered = key.isNotBlank(),
                    expanded = expanded == mode.name,
                ) { expanded = if (expanded == mode.name) null else mode.name }
                if (expanded == mode.name) {
                    ProviderKeyEditor(
                        keyText = keyText,
                        onKeyChange = { keyText = it; keySaved = false },
                        hint = ModelProviders.keyHint(mode),
                        saved = keySaved,
                        onSave = {
                            scope.launch {
                                settings.setProviderKey(mode, keyText)
                                keySaved = true
                                onAccountChanged()
                            }
                        },
                    )
                }
            }
            if (nvidia != null) {
                val key = serviceKeys[com.phoneuse.app.CompatibleEndpoints.serviceKey(nvidia.baseUrl)].orEmpty()
                val target = "compat:${nvidia.baseUrl}"
                ProviderRow(
                    title = nvidia.name,
                    subtitle = if (key.isNotBlank()) tr("Registered", "등록됨") else tr("Not registered", "미등록"),
                    registered = key.isNotBlank(),
                    expanded = expanded == target,
                ) { expanded = if (expanded == target) null else target }
                if (expanded == target) {
                    ProviderKeyEditor(
                        keyText = keyText,
                        onKeyChange = { keyText = it; keySaved = false },
                        hint = "nvapi-…",
                        saved = keySaved,
                        onSave = {
                            scope.launch {
                                settings.setCompatibleServiceKey(nvidia.baseUrl, keyText)
                                keySaved = true
                                onAccountChanged()
                            }
                        },
                    )
                }
            }
            for (preset in otherServices) {
                val key = serviceKeys[com.phoneuse.app.CompatibleEndpoints.serviceKey(preset.baseUrl)].orEmpty()
                val target = "compat:${preset.baseUrl}"
                ProviderRow(
                    title = preset.name,
                    subtitle = if (key.isNotBlank()) tr("Registered", "등록됨") else tr("Not registered", "미등록"),
                    registered = key.isNotBlank(),
                    expanded = expanded == target,
                ) { expanded = if (expanded == target) null else target }
                if (expanded == target) {
                    ProviderKeyEditor(
                        keyText = keyText,
                        onKeyChange = { keyText = it; keySaved = false },
                        hint = ModelProviders.keyHint(AuthMode.COMPATIBLE),
                        saved = keySaved,
                        onSave = {
                            scope.launch {
                                settings.setCompatibleServiceKey(preset.baseUrl, keyText)
                                keySaved = true
                                onAccountChanged()
                            }
                        },
                    )
                }
            }
        }
    }
}

/** A single-choice list row: label on the left, a radio on the right when [selected]. */
/** A provider row: tapping opens its key/sign-in editor; registered ones are marked. */
@Composable
private fun ProviderRow(title: String, subtitle: String, registered: Boolean, expanded: Boolean, first: Boolean = false, onClick: () -> Unit) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            Text(subtitle, fontSize = 12.5.sp, color = if (registered) c.textSub else c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(if (expanded) "⌄" else "›", fontSize = 13.5.sp, color = c.textSub)
    }
}

/** The inline API key field under a [ProviderRow]. */
@Composable
private fun ProviderKeyEditor(keyText: String, onKeyChange: (String) -> Unit, hint: String, saved: Boolean, onSave: () -> Unit) {
    val c = pu
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val fieldShape = RoundedCornerShape(14.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(fieldShape)
                .border(1.dp, c.inputBorder, fieldShape)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (keyText.isEmpty()) Text(hint, fontSize = 15.sp, color = c.textSub)
            BasicTextField(
                keyText,
                onKeyChange,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, color = c.text),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        PuButton(if (saved) tr("Saved", "저장됨") else tr("Save", "저장"), onSave, Modifier.fillMaxWidth(), height = 44.dp, radius = 12.dp, fontSize = 14)
    }
}

@Composable
private fun ChoiceRow(title: String, selected: Boolean, first: Boolean = false, onClick: () -> Unit) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title, Modifier.weight(1f), fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) c.accentText else c.text,
        )
        if (selected) PuRadio(true)
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = pu.textSub,
    )
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), content = content)
}

@Composable
private fun RowDivider(first: Boolean) {
    if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(pu.line))
}

/** A row with its current value on the right; [sub] goes under the title, [dot] before the value, [mono] for times. */
@Composable
private fun ValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    first: Boolean = false,
    sub: String? = null,
    dot: Color? = null,
    mono: Boolean = false,
) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            if (sub != null) Text(sub, fontSize = 12.5.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(dot))
            Spacer(Modifier.width(6.dp))
        }
        Text(value, style = if (mono) MonoStyle else TextStyle.Default, fontSize = 13.5.sp, color = c.textSub)
        Text(" ›", fontSize = 13.5.sp, color = c.textSub)
    }
}

/** Said wherever the ChatGPT plan is offered: a routine runs on its own schedule, with nobody tapping. */
private fun backgroundUseNote(): String =
    tr("Routines can also run in the background and use your plan without you tapping anything.", "루틴은 백그라운드에서도 실행되어 직접 누르지 않아도 요금제를 사용할 수 있어요.")

/** 권한 (board Settings): phone permissions, then the agent's permission mode and safety rules. */
@Composable
private fun PermissionsPage(
    permissions: List<PermissionStatus>,
    settings: SettingsStore,
    scope: CoroutineScope,
    account: AccountInfo,
    permissionMode: com.phoneuse.risk.PermissionMode,
    customAsk: Set<com.phoneuse.risk.RiskCategory>,
    understand: Boolean,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val c = pu
    val context = LocalContext.current
    var permissionChoice by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, tr("Back", "뒤로"), onBack)
            Text(tr("Permissions", "권한"), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text)
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 6.dp, bottom = 24.dp),
        ) {
            Section(tr("Phone permissions", "폰 권한"))
            Group {
                permissions.forEachIndexed { i, p ->
                    PermissionRow(p, first = i == 0) { Permissions.open(context, p.key) }
                }
            }
            Section(tr("Agent permissions", "에이전트 권한"))
            Group {
                ValueRow(
                    tr("Permission mode", "권한 모드"), label(PERMISSION_LABELS, permissionMode),
                    onClick = { permissionChoice = true },
                    first = true,
                )
                if (permissionMode == com.phoneuse.risk.PermissionMode.CUSTOM) {
                    for ((cat, name) in RISK_LABELS) {
                        SwitchRow(
                            name,
                            tr("Ask before this action", "이 작업은 묻기"),
                            cat in customAsk,
                        ) { ask -> scope.launch { settings.setCustomAskCategory(cat, ask) } }
                    }
                }
            }
            Section(tr("Notifications", "알림"))
            Group {
                SwitchRow(
                    UnderstandText.TITLE,
                    UnderstandText.subtitle(account.mode),
                    understand,
                ) { v -> scope.launch { UnderstandScheduler.setEnabled(context, v) } }
            }
        }
    }
    if (permissionChoice) {
        ChoiceDialog(
            tr("Permission mode", "권한 모드"), PERMISSION_LABELS, permissionMode,
            onDismiss = { permissionChoice = false },
            note = tr(
                "Ask every time: asks before every action. Auto: the AI judges what is risky (payments, deletes, sends, security) and asks only then. All allowed: does everything without asking, within the send and money limits. Custom: asks only for the items you check below.",
                "매번 묻기: 모든 작업 전에 매번 물어요. 자동: AI가 결제·삭제·전송·보안처럼 위험한 동작인지 판단해서 물어요. 전부 허용: 전송·금액 한도 안에서 묻지 않고 다 해요(위험할 수 있어요). 사용자 설정: 아래에서 체크한 항목만 물어요.",
            ),
        ) { v -> scope.launch { settings.setPermissionMode(v) } }
    }
}

/** A choice list in a dialog: picking one saves it and closes; [note] explains the setting under the title. */
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    note: String? = null,
    onSelect: (T) -> Unit,
) {
    val c = pu
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (note != null) {
                    Text(note, Modifier.padding(bottom = 8.dp), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                }
                for ((value, label) in options) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(selected = value == selected, role = Role.RadioButton) {
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PuRadio(value == selected)
                        Spacer(Modifier.width(12.dp))
                        Text(label, fontSize = 15.sp, color = c.text)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("Close", "닫기"), color = c.text) }
        },
    )
}

@Composable
private fun SwitchRow(
    title: String,
    sub: String,
    checked: Boolean,
    first: Boolean = false,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            Text(sub, fontSize = 12.5.sp, color = c.textSub)
        }
        PuSwitch(checked, onChange, title, enabled = enabled)
    }
}

@Composable
private fun PermissionRow(p: PermissionStatus, first: Boolean, onOpen: () -> Unit) {
    val c = pu
    RowDivider(first)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (p.granted) PuIcons.Check else PuIcons.Alert,
                contentDescription = if (p.granted) tr("Allowed", "허용됨") else tr("Needed", "필요"),
                tint = if (p.granted) c.success else c.accentText,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, fontSize = 15.sp, color = c.text)
                Text(
                    if (p.granted) tr("Allowed · ${p.purpose}", "허용됨 · ${p.purpose}") else p.purpose,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = c.textSub,
                )
            }
            Spacer(Modifier.width(8.dp))
            PuButton(tr("Open", "열기"), onOpen, kind = if (p.granted) ButtonKind.OUTLINE else ButtonKind.PRIMARY, height = 36.dp, radius = 12.dp, fontSize = 13)
        }
        val hint = p.hint
        if (hint != null && (!p.granted || p.key == PermissionKey.ASSISTANT)) {
            Text(
                hint,
                Modifier.padding(start = 28.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = c.textSub,
            )
        }
    }
}

/**
 * 민감정보 금고 (DESIGN-TASK-MEMORY.md §3.4/§7): entries with their label, kind, masked value and use policy,
 * the last few uses, and rename / delete. A value is never shown here — only the last four characters, and
 * only after the device is unlocked. The app fills it into a field directly, so the AI never reads it.
 */
@Composable
private fun VaultPage(
    vault: com.phoneuse.security.SecretVaultStore,
    scope: CoroutineScope,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = pu
    val context = LocalContext.current
    val entries by remember(vault) { vault.observe() }.collectAsState(emptyList())
    val masked = remember { mutableStateOf<Map<Long, String>>(emptyMap()) }

    /** After the credential screen comes back OK, decrypts into the mask map; no value is ever kept elsewhere. */
    suspend fun reveal(id: Long) {
        val value = try { vault.value(id) } catch (e: Exception) { null } ?: return
        masked.value = masked.value + (id to com.phoneuse.security.VaultMask.of(value))
    }

    var pendingShowId by remember { mutableStateOf<Long?>(null) }
    val unlockLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val id = pendingShowId
        pendingShowId = null
        // Only RESULT_OK (the credential screen confirmed) decrypts; a back-out shows nothing.
        if (id != null && result.resultCode == android.app.Activity.RESULT_OK) scope.launch { reveal(id) }
    }
    var deleting by remember { mutableStateOf<Long?>(null) }
    var renaming by remember { mutableStateOf<com.phoneuse.security.SecretEntry?>(null) }

    // The decrypted value lives only in this Composable, for as long as the masked text shows.
    DisposableEffect(Unit) {
        onDispose { masked.value = emptyMap() }
    }

    /** 보기: the device lock first (its own credential screen, no library), then the mask; the value stays here. */
    fun show(id: Long) {
        val keyguard = context.getSystemService(android.app.KeyguardManager::class.java)
        val intent = keyguard?.createConfirmDeviceCredentialIntent(
            tr("Show vault entry", "금고 항목 보기"),
            tr("Unlock to see the saved value", "잠금을 해제하면 저장된 값을 볼 수 있어요"),
        )
        if (intent == null) {
            // Nothing to confirm (an unlocked device without a lock screen): show it right away.
            scope.launch { reveal(id) }
            return
        }
        pendingShowId = id
        unlockLauncher.launch(intent)
    }

    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, tr("Back", "뒤로"), onBack)
            Text(tr("Secret vault", "민감정보 금고"), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
        ) {
            Section(tr("Saved", "보관 중"))
            Group {
                if (entries.isEmpty()) {
                    Text(
                        tr(
                            "Nothing saved yet. Say “save my home address” in a task and it lands here, encrypted.",
                            "아직 없어요. 대화에서 “집 주소 저장해줘”라고 하면 여기에 암호화되어 쌓여요.",
                        ),
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = c.textSub,
                    )
                }
                entries.forEachIndexed { i, e ->
                    RowDivider(i == 0)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(e.label, fontSize = 15.sp, color = c.text)
                            Text(
                                listOf(e.kind.label, e.policy.label, masked.value[e.id] ?: "••••").joinToString(" · "),
                                fontSize = 12.5.sp,
                                color = c.textSub,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            tr("Show", "보기"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.accentText,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { show(e.id) }.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                        Text(
                            tr("Rename", "이름 변경"),
                            fontSize = 13.sp,
                            color = c.textSub,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { renaming = e }.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                        Text(
                            tr("Delete", "삭제"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.danger,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { deleting = e.id }.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            Text(
                tr(
                    "When a task needs one of these, you get a card naming the entry and the field; the app types the value in itself.",
                    "작업 중에 필요하면 항목 이름과 입력할 칸을 카드로 보여줘요. 값은 앱이 직접 입력하고 보여주지 않아요.",
                ),
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = c.textSub,
            )
        }
    }

    val deleteId = deleting
    if (deleteId != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("Delete vault entry", "금고 항목 삭제")) },
            text = { Text(tr("The value is gone for good. Nothing can fill it into a field after this.", "값이 완전히 지워져요. 이후로는 어떤 칸에도 채울 수 없어요.")) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch { try { vault.delete(deleteId) } catch (e: Exception) { Toast.makeText(context, tr("Couldn't delete", "삭제하지 못했어요"), Toast.LENGTH_SHORT).show() } }
                }) { Text(tr("Delete", "삭제")) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Cancel", "취소")) } },
        )
    }

    val renameTarget = renaming
    if (renameTarget != null) {
        var label by remember { mutableStateOf(renameTarget.label) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(tr("Rename", "이름 변경")) },
            text = {
                Column {
                    DialogField(label, { label = it }, renameTarget.label, 56.dp, singleLine = true, label = tr("Name the AI sees", "AI가 보는 이름"))
                    Text(
                        tr("The AI sees this name, never the value.", "AI는 이 이름만 보고 값은 몰라요."),
                        fontSize = 12.5.sp,
                        color = pu.textSub,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    renaming = null
                    scope.launch {
                        try {
                            vault.update(renameTarget.id, label, renameTarget.kind, renameTarget.policy)
                        } catch (e: Exception) {
                            Toast.makeText(context, tr("Couldn't rename", "이름을 바꾸지 못했어요"), Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text(tr("Save", "저장")) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(tr("Cancel", "취소")) } },
        )
    }
}
