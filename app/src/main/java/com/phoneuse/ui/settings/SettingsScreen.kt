package com.phoneuse.ui.settings

import com.phoneuse.understand.UnderstandScheduler
import com.phoneuse.understand.UnderstandText
import com.phoneuse.i18n.tr
import android.content.ActivityNotFoundException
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
import com.phoneuse.app.ControlSpeed
import com.phoneuse.app.FontSize
import com.phoneuse.app.QuietHours
import com.phoneuse.app.ScreenContent
import com.phoneuse.app.UnfoldedLayout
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
    var styleDialog by remember { mutableStateOf(false) }
    var aboutDialog by remember { mutableStateOf(false) }
    var choice by rememberSaveable { mutableStateOf<Choice?>(null) }
    var permissionsOpen by rememberSaveable { mutableStateOf(false) }
    var licensesOpen by rememberSaveable { mutableStateOf(false) }
    var apiSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    // A shorter retention that would delete conversations at once: (days, how many) until confirmed.
    var shorten by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val modelAuto by settings.modelAuto.collectAsState(true)
    val retention by settings.retentionDays.collectAsState(0)
    val confirmSend by settings.confirmSend.collectAsState(true)
    val permissionMode by settings.permissionMode.collectAsState(com.phoneuse.risk.PermissionMode.CONSERVATIVE)
    val approvalScope by settings.approvalScope.collectAsState(com.phoneuse.agent.ApprovalScope.APP)
    val riskJudge by settings.riskJudge.collectAsState(true)
    val understand by settings.understandNotifications.collectAsState(true)
    val assistAction by settings.assistAction.collectAsState(SettingsStore.DEFAULT_ASSIST_ACTION)
    val speed by settings.controlSpeed.collectAsState(ControlSpeed.NORMAL)
    val summaryMinute by settings.summaryMinute.collectAsState(SettingsStore.DEFAULT_SUMMARY_MINUTE)
    val quiet by settings.quietHours.collectAsState(QuietHours())
    val fontSize by settings.fontSize.collectAsState(FontSize.DEFAULT)
    val unfolded by settings.unfoldedLayout.collectAsState(UnfoldedLayout.SIDE_BY_SIDE)
    val voice by settings.voiceLanguage.collectAsState(SettingsStore.DEFAULT_VOICE_LANGUAGE)
    val dictationWait by settings.dictationWaitSeconds.collectAsState(SettingsStore.DEFAULT_DICTATION_WAIT_SECONDS)
    val readAloud by settings.readAloud.collectAsState(false)
    val screenContent by settings.screenContent.collectAsState(ScreenContent.TEXT_ONLY)
    val surfaceOn by settings.mcpSurface.collectAsState(false)

    if (permissionsOpen) {
        BackHandler { permissionsOpen = false }
        PermissionsPage(permissions, onBack = { permissionsOpen = false }, modifier = modifier)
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
            ConnectionTop(settings, account, model, scope, onAccountChanged) { apiSettingsOpen = true }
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
                SwitchRow(tr("Web search", "웹 검색"), tr("Looks things up on the web when needed and shows sources", "필요하면 웹에서 찾아보고 출처를 보여줘요"), webSearch) { v -> scope.launch { settings.setWebSearch(v) } }
                SubRow(tr("Connectors", "커넥터"), connectorsSummary.ifEmpty { tr("Google, Notion, MCP servers", "Google, Notion, MCP 서버") }, onClick = onOpenConnectors)
            }

            Section(tr("Permissions and checks", "권한과 확인"))
            Group {
                val missing = permissions.count { !it.granted }
                ValueRow(
                    tr("Phone permissions", "폰 권한"),
                    if (missing == 0) tr("All allowed", "모두 허용") else tr("$missing needed", "${missing}개 필요"),
                    onClick = { permissionsOpen = true },
                    sub = tr("Accessibility, files, notifications, location", "접근성, 파일, 알림, 위치"),
                    dot = if (missing == 0) c.success else c.accentText,
                    first = true,
                )
                ValueRow(
                    tr("Permission mode", "권한 모드"), label(PERMISSION_LABELS, permissionMode),
                    onClick = { choice = Choice.PERMISSION },
                )
                ValueRow(
                    tr("Approval memory", "승인 기억 범위"), label(SCOPE_LABELS, approvalScope),
                    onClick = { choice = Choice.APPROVAL_SCOPE },
                    sub = tr("In auto mode, how long one approval is remembered", "자동 모드에서 승인 한 번을 어디까지 기억할까요"),
                )
                // Money, security and deletion are the user's always-confirm scope.
                LockRow(tr("Confirm before payments and transfers", "결제 · 송금 전 확인"))
                LockRow(tr("You enter passwords yourself", "비밀번호 입력은 직접"))
                LockRow(tr("Confirm before deleting", "삭제 전 확인"))
                SwitchRow(
                    tr("Confirm before sending messages", "메시지 보내기 전 확인"),
                    tr("Asks before sending, calling or posting. Off: texts still confirm", "보내기·전화·게시 전에 물어봐요. 꺼도 문자는 확인해요"),
                    confirmSend,
                ) { v -> scope.launch { settings.setConfirmSend(v) } }
                SwitchRow(
                    tr("AI safety check", "AI 안전 검사"),
                    tr("The AI watches the screen and asks before paying, sending or deleting", "AI가 화면을 보고 결제·전송·삭제 전에 확인받아요"),
                    riskJudge,
                ) { v -> scope.launch { settings.setRiskJudge(v) } }
                SwitchRow(
                    tr("Outside agent access", "외부 에이전트 연결"),
                    tr("Lets outside agents use five phone tools over a local connection", "바깥 에이전트가 폰 도구 다섯을 이 폰 안의 주소로 쓰게 해요"),
                    surfaceOn,
                ) { v -> scope.launch { settings.setMcpSurface(v) } }
                ValueRow(tr("Screen content sent to the model", "모델에 보내는 화면 내용"), label(SCREEN_LABELS, screenContent), onClick = { choice = Choice.SCREEN })
                SwitchRow(UnderstandText.TITLE, UnderstandText.subtitle(account.mode), understand) { v ->
                    scope.launch { UnderstandScheduler.setEnabled(context, v) }
                }
            }

            Section(tr("Behavior", "동작"))
            Group {
                ValueRow(tr("Control speed", "조작 속도"), label(SPEED_LABELS, speed), onClick = { choice = Choice.SPEED }, first = true)
                ValueRow(tr("Press and hold side button", "측면 버튼 길게 누르기"), label(ASSIST_LABELS, assistAction), onClick = { choice = Choice.ASSIST })
                SubRow(
                    tr("Tone and name", "말투와 호칭"),
                    styleSummary(memory.personalization),
                    onClick = { styleDialog = true },
                )
                SubRow(
                    tr("Tell me about you", "나에 대해 알려주기"),
                    memory.personalization.about.trim().ifEmpty { tr("Job, where you live, interests", "직업, 사는 곳, 관심사") },
                    onClick = { aboutDialog = true },
                )
                SubRow(
                    tr("Manage memory", "메모리 관리"),
                    if (memory.enabled) tr("${memory.count} things remembered", "기억하고 있는 것 ${memory.count}개") else tr("Off · ${memory.count} things remembered", "꺼짐 · 기억하고 있는 것 ${memory.count}개"),
                    onClick = onOpenMemory,
                )
                SwitchRow(tr("Use memory", "기억 사용"), tr("Uses what it remembered when answering", "답할 때 기억해 둔 것을 참고해요"), memory.enabled) { v -> scope.launch { settings.setMemoryEnabled(v) } }
                SwitchRow(
                    tr("Remember from chats automatically", "대화에서 자동으로 기억"),
                    tr("Saves new things you share, like family, places and tastes", "가족, 장소, 취향처럼 새로 알려준 것을 저장해요"),
                    memory.autoRemember,
                    enabled = memory.enabled,
                ) { v -> scope.launch { settings.setAutoRemember(v) } }
                ValueRow(tr("Keep chat history", "대화 기록 보관"), label(RETENTION_LABELS, retention), onClick = { choice = Choice.RETENTION })
                SubRow(tr("Notification summary", "알림 요약"), tr("Sorts incoming notifications into replies, money and parcels", "받은 알림을 답장 필요 · 돈 · 택배로 묶어 봐요"), onClick = onOpenDigest)
                SubRow(tr("Proactive help", "알아서 챙기기"), tr("Tells you before you ask · briefing, leaving, replies, anniversaries", "물어보기 전에 먼저 알려줘요 · 브리핑, 출발, 답장, 기념일"), onClick = onOpenNudges)
                ValueRow(tr("Daily summary", "오늘 요약 받기"), summaryLabel(summaryMinute), onClick = { choice = Choice.SUMMARY }, mono = summaryMinute >= 0)
                ValueRow(tr("Quiet hours", "방해하지 않는 시간"), quietLabel(quiet), onClick = { choice = Choice.QUIET }, mono = quiet.on)
                ValueRow(tr("Theme", "테마"), THEME_OPTIONS.first { it.first == theme }.second, onClick = { themeDialog = true })
                ValueRow(tr("Text size", "글자 크기"), label(FONT_LABELS, fontSize), onClick = { choice = Choice.FONT })
                ValueRow(tr("On the unfolded screen", "펼친 화면에서"), label(UNFOLDED_LABELS, unfolded), onClick = { choice = Choice.UNFOLDED })
                ValueRow(tr("Speak by voice", "음성으로 말하기"), label(VOICE_LABELS, voice), onClick = { choice = Choice.VOICE })
                ValueRow(tr("Dictation wait time", "받아쓰기 대기 시간"), label(DICTATION_WAIT_LABELS, dictationWait), onClick = { choice = Choice.DICTATION_WAIT })
                SwitchRow(tr("Read answers aloud", "답 소리 내어 읽기"), tr("Reads the answer when a task finishes", "작업이 끝나면 답을 읽어 줘요"), readAloud) { v -> scope.launch { settings.setReadAloud(v) } }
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
            Choice.SPEED -> ChoiceDialog(
                tr("Control speed", "조작 속도"), SPEED_LABELS, speed, close,
                note = tr("How long it waits for the screen to change. If it keeps mis-tapping on a slow phone or app, try ‘Slow’.", "화면이 바뀌기를 기다리는 시간이에요. 느린 폰이나 앱에서 자꾸 헛누르면 ‘천천히’로 바꿔 보세요."),
            ) { v -> scope.launch { settings.setControlSpeed(v) } }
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
            Choice.SCREEN -> ChoiceDialog(
                tr("Screen content sent to the model", "모델에 보내는 화면 내용"), SCREEN_LABELS, screenContent, close,
                note = tr(
                    "With ‘Text only’, reads carry the text and structure of the screen, not the capture — the model asks for a screenshot when the answer needs the visual. Screens made only of images get harder to handle.",
                    "‘글자만’이면 읽기에 화면의 글자와 구조만 담겨요 — 캡처는 모델이 시각 확인이 필요할 때 요청해요. 그림으로만 된 화면은 다루기 어려워져요.",
                ),
            ) { v -> scope.launch { settings.setScreenContent(v) } }
            Choice.PERMISSION -> ChoiceDialog(
                tr("Permission mode", "권한 모드"), PERMISSION_LABELS, permissionMode, close,
                note = tr(
                    "Ask every time: ask before phone actions. Auto: reading, typing and opening apps go ahead; sending, paying and deleting still ask. All allowed: everything goes ahead within the send and money limits.",
                    "매번 묻기: 폰 조작 전에 매번 물어요. 자동: 읽기·입력·앱 열기는 묻지 않고, 보내기·결제·삭제는 물어요. 전부 허용: 전송·금액 한도 안에서는 전부 자동으로 해요.",
                ),
            ) { v -> scope.launch { settings.setPermissionMode(v) } }
            Choice.APPROVAL_SCOPE -> ChoiceDialog(
                tr("Approval memory", "승인 기억 범위"), SCOPE_LABELS, approvalScope, close,
                note = tr(
                    "In auto mode, how long an approval is remembered: this task, while the app is open, or forever.",
                    "자동 모드에서 승인 한 번을 어디까지 기억할까요: 이번 작업, 앱 켜진 동안, 영구.",
                ),
            ) { v -> scope.launch { settings.setApprovalScope(v) } }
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
    if (styleDialog) {
        StyleDialog(memory.personalization, onSave = { p -> scope.launch { settings.setPersonalization(p) } }, onDismiss = { styleDialog = false })
    }
    if (aboutDialog) {
        AboutDialog(memory.personalization.about, onSave = { text ->
            scope.launch { settings.setPersonalization(memory.personalization.copy(about = text)) }
        }, onDismiss = { aboutDialog = false })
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
private fun StyleDialog(initial: Personalization, onSave: (Personalization) -> Unit, onDismiss: () -> Unit) {
    val c = pu
    var name by rememberSaveable { mutableStateOf(initial.callName) }
    var polite by rememberSaveable { mutableStateOf(initial.polite) }
    var length by rememberSaveable { mutableStateOf(initial.length) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(tr("Tone and name", "말투와 호칭"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Name to call you", "부를 이름"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                DialogField(name, { name = it.take(30) }, tr("e.g. Alex", "예: 지민님"), 48.dp, singleLine = true, label = tr("Name to call you", "부를 이름"))
                Text(tr("Tone", "말투"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                Segmented(listOf(true to tr("Formal", "존댓말"), false to tr("Casual", "반말")), polite, { polite = it })
                Text(tr("Answer length", "답 길이"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                Segmented(AnswerLength.entries.map { it to it.label }, length, { length = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(initial.copy(callName = name.trim(), polite = polite, length = length))
                onDismiss()
            }) { Text(tr("Save", "저장"), color = c.text, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancel", "취소"), color = c.text, fontSize = 15.sp) }
        },
    )
}

@Composable
private fun AboutDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val c = pu
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(tr("Tell me about you", "나에 대해 알려주기"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Always used when answering. Write only what you want me to know, like your job, where you live or your interests.", "답할 때 늘 참고해요. 직업, 사는 곳, 관심사처럼 알려주고 싶은 것만 써 주세요."), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                DialogField(
                    text,
                    { text = it.take(Personalization.ABOUT_MAX) },
                    tr("e.g. I work as a developer in Seattle. I hike on weekends.", "예: 판교에서 개발자로 일해요. 주말엔 등산을 다녀요."),
                    140.dp,
                    singleLine = false,
                    label = tr("About you", "나에 대해"),
                )
                Text(
                    "${text.length} / ${Personalization.ABOUT_MAX}",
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
                onSave(text.trim())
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
    model: String,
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
        Text(
            if (model.isBlank()) tr("Choose a model", "모델을 골라 주세요") else modelDisplayName(model),
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            fontSize = 13.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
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
 * API settings: subscriptions first (ChatGPT), then every API provider's key editor ([AccountCard]) and the
 * profile chain ([ProfileSection]). Opened from Connection's 편집 button.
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
            Section(tr("Profiles", "프로필"))
            ProfileSection(settings, http, account, scope, onAccountChanged)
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
    var servicesOpen by rememberSaveable { mutableStateOf(false) }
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
            if (otherServices.isNotEmpty()) {
                RowDivider(false)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(role = Role.Button) { servicesOpen = !servicesOpen }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Services", "서비스 목록"), fontSize = 15.sp, color = c.text)
                        Text(tr("More API services you can register", "더 등록할 수 있는 API 서비스"), fontSize = 12.5.sp, color = c.textSub)
                    }
                    Text("${otherServices.size}${tr(" items", "개")} ${if (servicesOpen) "⌄" else "›"}", fontSize = 13.5.sp, color = c.textSub)
                }
                if (servicesOpen) {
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
        // Board Settings: the way to the Usage screen.
        Box(Modifier.padding(horizontal = 16.dp)) { UsageSummary(onOpenUsage) }
    }
}

/**
 * The model-profile chain (main first, then fallbacks in order) under Connection's main row, the add form
 * (test-gated), the main profile's inline edit (saved through the legacy keys, which mirror profile 0), and
 * the LIGHT slot's profilechoice. Profiles are OpenAI-compatible endpoints (address + key + model).
 */
@Composable
private fun ProfileSection(
    settings: SettingsStore,
    http: OkHttpClient,
    account: AccountInfo,
    scope: CoroutineScope,
    onAccountChanged: () -> Unit,
) {
    val c = pu
    val profiles by settings.modelProfiles.collectAsState(emptyList())
    val lightSlot by settings.slotProfile(ModelSlot.LIGHT).collectAsState(null)
    var lightDialog by remember { mutableStateOf(false) }
    var testingId by remember { mutableStateOf<String?>(null) }
    var rowNotes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // Main edit fields; loaded when the edit opens.
    var editOpen by remember { mutableStateOf(false) }
    var editUrl by rememberSaveable { mutableStateOf("") }
    var editKey by rememberSaveable { mutableStateOf("") }
    var editModel by rememberSaveable { mutableStateOf("") }
    var editError by remember { mutableStateOf<String?>(null) }
    // Add-form fields.
    var addOpen by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var addNote by remember { mutableStateOf<String?>(null) }
    var testedFor by remember { mutableStateOf<String?>(null) }
    var modelOptions by remember { mutableStateOf<List<String>?>(null) }
    val snapshot = "$url|$key|$model"
    val tested = testedFor == snapshot && model.isNotBlank()

    suspend fun ping(baseUrl: String, apiKey: String, modelId: String): String {
        val client = ChatCompletionsClient(
            ModelProviders.compatibleEndpoint(baseUrl), apiKey,
            ModelOptions(modelId, fast = false, effort = "low"), http,
        )
        val tool = ToolSpec("ping", "Connection check tool", JsonObject(mapOf("type" to JsonPrimitive("object"), "properties" to JsonObject(emptyMap()))))
        val turn = client.next("ping", listOf(InputItem.UserText("ping")), listOf(tool)) {}
        // A server that cannot take tools rejects this call; one that accepts it may still answer with text.
        return if (turn.calls.isNotEmpty()) tr("Connected · tool call OK", "연결됨 · 도구 호출 확인") else tr("Connected · tools parameter accepted", "연결됨 · 도구 파라미터 수락 확인")
    }

    suspend fun testProfile(p: ModelProfile): String {
        val apiKey = settings.profileKey(p.id) ?: settings.providerKey(account.mode).first()
        val parsed = com.phoneuse.app.CompatibleEndpoints.parse(p.baseUrl)
        return if (p.baseUrl.isNotBlank() && parsed is com.phoneuse.app.CompatibleEndpoints.Parsed.Ok) {
            ModelProviders.listModels(AuthMode.COMPATIBLE, apiKey, http, parsed.baseUrl)
            if (p.model.isBlank()) tr("Connected · model list OK", "연결됨 · 모델 목록 확인") else ping(parsed.baseUrl, apiKey, p.model)
        } else {
            ModelProviders.listModels(account.mode, apiKey, http)
            tr("Connected · model list OK", "연결됨 · 모델 목록 확인")
        }
    }

    Group {
        profiles.forEachIndexed { index, p ->
            RowDivider(index > 0)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (index == 0) tr("Main", "메인") else tr("Fallback $index", "폴백$index"),
                    Modifier.clip(RoundedCornerShape(6.dp)).background(c.sunken).padding(horizontal = 7.dp, vertical = 2.dp),
                    fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = c.textSub,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.model.ifBlank { p.label }.ifBlank { tr("No model", "모델 없음") }, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(
                        p.baseUrl.takeIf { it.isNotBlank() }?.let { com.phoneuse.app.CompatibleEndpoints.displayHost(it) },
                        p.label.takeIf { it.isNotBlank() && it != p.model },
                    ).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, fontSize = 12.5.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(
                    enabled = testingId == null,
                    onClick = {
                        testingId = p.id
                        scope.launch {
                            val note = try {
                                testProfile(p)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                e.message ?: tr("Couldn't connect", "연결하지 못했어요")
                            }
                            testingId = null
                            rowNotes = rowNotes + (p.id to note)
                        }
                    },
                ) { Text(if (testingId == p.id) tr("Testing…", "테스트 중…") else tr("Test", "테스트"), color = c.text, fontSize = 13.5.sp) }
                if (index == 0) {
                    TextButton(onClick = {
                        editOpen = !editOpen
                        editError = null
                        if (editOpen) {
                            editUrl = p.baseUrl
                            editModel = p.model
                            scope.launch { editKey = settings.profileKey(p.id) ?: settings.providerKey(account.mode).first() }
                        }
                    }) { Text(tr("Edit", "편집"), color = c.text, fontSize = 13.5.sp) }
                } else {
                    TextButton(onClick = {
                        scope.launch {
                            if (lightSlot == p.id) settings.setSlotProfile(ModelSlot.LIGHT, null)
                            settings.writeSecret("profile_${p.id}", null)
                            settings.setModelProfiles(profiles.filter { it.id != p.id })
                        }
                    }) { Text(tr("Delete", "삭제"), color = c.danger, fontSize = 13.5.sp) }
                }
            }
            rowNotes[p.id]?.let { note ->
                Text(
                    note,
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    fontSize = 12.5.sp,
                    color = if (note.startsWith("연결") || note.startsWith("Connected")) c.success else c.danger,
                )
            }
            if (index == 0 && editOpen) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (account.mode == AuthMode.COMPATIBLE) {
                        Text(tr("Server address", "서버 주소"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                        CompatibleField(editUrl, { editUrl = it }, "https://…/v1", secret = false)
                    }
                    Text(tr("API key", "API 키"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                    CompatibleField(editKey, { editKey = it }, tr("API key", "API 키"), secret = true)
                    Text(tr("Model", "모델"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                    CompatibleField(editModel, { editModel = it }, tr("Model", "모델"), secret = false)
                    editError?.let { Text(it, fontSize = 12.5.sp, color = c.danger) }
                    PuButton(tr("Save", "저장"), {
                        scope.launch {
                            // The legacy setters mirror profile 0 (syncMainProfile), so this form and the one below agree.
                            var parsedUrl: String? = null
                            var valid = true
                            if (account.mode == AuthMode.COMPATIBLE) {
                                when (val parsed = com.phoneuse.app.CompatibleEndpoints.parse(editUrl)) {
                                    is com.phoneuse.app.CompatibleEndpoints.Parsed.Ok -> parsedUrl = parsed.baseUrl
                                    else -> {
                                        editError = tr("Enter the server address, e.g. https://openrouter.ai/api/v1", "서버 주소를 넣어 주세요. 예: https://openrouter.ai/api/v1")
                                        valid = false
                                    }
                                }
                            }
                            if (valid) {
                                parsedUrl?.let { settings.setCompatibleBaseUrl(it) }
                                if (account.mode != AuthMode.CHATGPT) settings.setProviderKey(account.mode, editKey)
                                settings.setModel(editModel)
                                editOpen = false
                                onAccountChanged()
                            }
                        }
                    }, Modifier.fillMaxWidth(), height = 44.dp, radius = 12.dp, fontSize = 14)
                }
            }
        }
        RowDivider(profiles.isEmpty())
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(role = Role.Button) { addOpen = !addOpen; addNote = null }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr("Add profile", "프로필 추가"), Modifier.weight(1f), fontSize = 15.sp, color = c.accentText)
            Text(if (addOpen) "⌄" else "›", fontSize = 13.5.sp, color = c.textSub)
        }
    }

    if (addOpen) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(tr("Name (optional)", "이름 (선택)"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
            CompatibleField(name, { name = it }, tr("e.g. Backup server", "예: 예비 서버"), secret = false)
        }
        PresetList("add-presets", url) { url = it }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(tr("Server address", "서버 주소"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
            CompatibleField(url, { url = it }, "https://…/v1", secret = false)
            Text(tr("API key", "API 키"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
            CompatibleField(key, { key = it }, tr("API key", "API 키"), secret = true)
            Text(tr("Model", "모델"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
            CompatibleField(model, { model = it }, tr("Model id", "모델 ID"), secret = false)
            addNote?.let { Text(it, fontSize = 12.5.sp, color = if (it.startsWith("연결") || it.startsWith("Connected")) c.success else c.danger) }
            fun parsedUrl(): String? = when (val parsed = com.phoneuse.app.CompatibleEndpoints.parse(url)) {
                is com.phoneuse.app.CompatibleEndpoints.Parsed.Ok -> parsed.baseUrl
                com.phoneuse.app.CompatibleEndpoints.Parsed.NeedsHttps -> {
                    addNote = tr("Plain http works only for a server on this phone (localhost). Use https for other servers.", "http 주소는 이 폰 안의 서버(localhost)만 쓸 수 있어요. 다른 서버는 https 주소를 넣어 주세요.")
                    null
                }
                com.phoneuse.app.CompatibleEndpoints.Parsed.Invalid -> {
                    addNote = tr("Enter the server address, e.g. https://openrouter.ai/api/v1", "서버 주소를 넣어 주세요. 예: https://openrouter.ai/api/v1")
                    null
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PuButton(tr("Load models", "모델 목록 불러오기"), {
                    val baseUrl = parsedUrl() ?: return@PuButton
                    busy = true
                    addNote = null
                    scope.launch {
                        try {
                            val listed = ModelProviders.listModels(AuthMode.COMPATIBLE, key.trim(), http, baseUrl)
                            busy = false
                            if (listed.isEmpty()) addNote = tr("That server listed no models", "서버가 모델을 알려 주지 않았어요") else modelOptions = listed
                        } catch (e: CancellationException) {
                            busy = false
                            throw e
                        } catch (e: Exception) {
                            busy = false
                            addNote = e.message ?: tr("Couldn't load the model list", "모델 목록을 불러오지 못했어요")
                        }
                    }
                }, Modifier.weight(1f), kind = ButtonKind.OUTLINE, height = 44.dp, radius = 12.dp, fontSize = 13, enabled = !busy)
                PuButton(if (tested) tr("Connected", "연결됨") else tr("Test", "테스트"), {
                    val baseUrl = parsedUrl() ?: return@PuButton
                    if (model.isBlank()) {
                        addNote = tr("Enter a model id first", "모델 ID를 먼저 넣어 주세요")
                        return@PuButton
                    }
                    busy = true
                    addNote = null
                    scope.launch {
                        try {
                            ModelProviders.listModels(AuthMode.COMPATIBLE, key.trim(), http, baseUrl)
                            val note = ping(baseUrl, key.trim(), model.trim())
                            busy = false
                            testedFor = snapshot
                            addNote = note
                        } catch (e: CancellationException) {
                            busy = false
                            throw e
                        } catch (e: Exception) {
                            busy = false
                            testedFor = null
                            addNote = e.message ?: tr("Couldn't connect", "연결하지 못했어요")
                        }
                    }
                }, Modifier.weight(1f), height = 44.dp, radius = 12.dp, fontSize = 13, enabled = !busy, loading = busy)
            }
            PuButton(tr("Add", "추가"), {
                val baseUrl = parsedUrl() ?: return@PuButton
                val id = "p" + System.currentTimeMillis().toString(36)
                val profile = ModelProfile(
                    id = id,
                    label = name.trim().ifBlank { com.phoneuse.app.CompatibleEndpoints.displayHost(baseUrl) },
                    baseUrl = baseUrl,
                    model = model.trim(),
                )
                // Right behind the main profile: the first fallback a switch reaches.
                val updated = profiles.toMutableList().apply { add(1.coerceAtMost(size), profile) }
                scope.launch {
                    settings.setModelProfiles(updated, mapOf(id to key.trim()))
                    name = ""; url = ""; key = ""; model = ""
                    testedFor = null; addNote = null; addOpen = false
                }
            }, Modifier.fillMaxWidth(), height = 44.dp, radius = 12.dp, fontSize = 14, enabled = tested && !busy)
        }
    }

    Group {
        val lightLabel = lightSlot?.let { id -> profiles.firstOrNull { it.id == id } }
            ?.let { it.label.ifBlank { it.model } }
            ?: tr("Follow main", "메인 따라감")
        ValueRow(tr("Light-call model", "가벼운 호출용 모델"), lightLabel, onClick = { lightDialog = true }, first = true)
    }
    if (lightDialog) {
        val options = listOf<Pair<String?, String>>(null to tr("None (follow main)", "없음 (메인 따라감)")) +
            profiles.map { it.id to listOf(it.label, it.model).filter { s -> s.isNotBlank() }.distinct().joinToString(" · ") }
        ChoiceDialog(tr("Light-call model", "가벼운 호출용 모델"), options, lightSlot, onDismiss = { lightDialog = false }) { id ->
            scope.launch { settings.setSlotProfile(ModelSlot.LIGHT, id) }
        }
    }
    modelOptions?.let { listed ->
        ChoiceDialog(tr("Models", "모델"), listed.map { it to it }, model, onDismiss = { modelOptions = null }) { model = it }
    }
}

/** The known compatible servers, collapsed behind a "서비스 목록" row until opened. */
@Composable
private fun PresetList(saveKey: String, selectedUrl: String, onPick: (String) -> Unit) {
    val c = pu
    var open by rememberSaveable(saveKey) { mutableStateOf(false) }
    val presets = com.phoneuse.app.CompatibleEndpoints.PRESETS
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.Button) { open = !open }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Services", "서비스 목록"), Modifier.weight(1f), fontSize = 15.sp, color = c.text)
        Text("${presets.size}${tr(" items", "개")} ${if (open) "⌄" else "›"}", fontSize = 13.5.sp, color = c.textSub)
    }
    if (!open) return
    val (hosted, onPhone) = presets.partition { it.needsKey }
    for ((title, group) in listOf(tr("Online services", "온라인 서비스") to hosted, tr("On this phone or the LAN", "이 폰·LAN에서 실행") to onPhone)) {
        Text(
            title,
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub,
        )
        Group {
            for ((index, p) in group.withIndex()) {
                ChoiceRow(p.name, p.baseUrl == selectedUrl.trim(), first = index == 0) { onPick(p.baseUrl) }
            }
        }
    }
}

@Composable
private fun CompatibleField(value: String, onChange: (String) -> Unit, placeholder: String, secret: Boolean) {
    val c = pu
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
        if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub, maxLines = 1)
        BasicTextField(
            value,
            onChange,
            singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri, autoCorrectEnabled = false),
            textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, color = c.text),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth(),
        )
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
private fun UsageSummary(onOpenUsage: () -> Unit) {
    val c = pu
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = tr("View usage", "사용량 보기"), onClick = onOpenUsage)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Usage", "사용량"), Modifier.weight(1f), fontSize = 14.sp, color = c.text)
        Text("›", fontSize = 13.5.sp, color = c.textSub)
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

/** "폰 권한" (board Settings → 연결): each permission with what it is for and the way to grant it. */
@Composable
private fun PermissionsPage(permissions: List<PermissionStatus>, onBack: () -> Unit, modifier: Modifier) {
    val c = pu
    val context = LocalContext.current
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, tr("Back", "뒤로"), onBack)
            Text(tr("Phone permissions", "폰 권한"), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text)
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 6.dp, bottom = 24.dp),
        ) {
            Group {
                permissions.forEachIndexed { i, p ->
                    PermissionRow(p, first = i == 0) { Permissions.open(context, p.key) }
                }
            }
        }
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
private fun LockRow(title: String, first: Boolean = false) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 15.sp, color = c.text)
        Text(
            tr("Always", "항상"),
            Modifier.clip(RoundedCornerShape(6.dp)).background(c.sunken).padding(horizontal = 7.dp, vertical = 2.dp),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = c.textSub,
        )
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
