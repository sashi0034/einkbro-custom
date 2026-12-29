package info.plateaukao.einkbro.security

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.RadioButton
import androidx.compose.material.RadioButtonDefaults
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.TextFieldDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardCapslock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import info.plateaukao.einkbro.R
import info.plateaukao.einkbro.activity.PinSettingsActivity
import info.plateaukao.einkbro.activity.ProtectedActivity
import info.plateaukao.einkbro.view.EBToast
import info.plateaukao.einkbro.view.compose.ListScaffold
import info.plateaukao.einkbro.view.compose.MyTheme
import info.plateaukao.einkbro.view.compose.ThemedDialogWindowFrame
import info.plateaukao.einkbro.view.compose.ebItemFrame
import info.plateaukao.einkbro.view.compose.themedItemShape
import info.plateaukao.einkbro.view.dialog.compose.HorizontalSeparator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PinSettingsStep {
    VERIFY,
    OVERVIEW,
    SETUP,
    CHANGE_PIN,
}

private enum class ShiftMode {
    OFF,
    ONCE,
    LOCKED,
}

@Composable
internal fun PinUnlockScreen(activity: ProtectedActivity) {
    val scope = rememberCoroutineScope()
    val isNumericPin = remember { AppLock.isNumericPin }
    var error by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var wait by remember { mutableStateOf(AppLock.remainingSeconds()) }
    WaitTicker(wait) { wait = it }

    MyTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colors.background) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
                contentAlignment = Alignment.Center,
            ) {
                PinChallengeContent(
                    title = stringResource(R.string.pin_locked),
                    submitLabel = stringResource(R.string.pin_unlock),
                    isNumericPin = isNumericPin,
                    showHeaderIcon = true,
                    showCancel = true,
                    busy = busy,
                    wait = wait,
                    errorRes = error,
                    onClearError = { error = 0 },
                    onCancel = { activity.finish() },
                    onSubmit = { pin, onFinished ->
                        if (busy || wait > 0) return@PinChallengeContent
                        if (!PinPolicy.valid(pin)) {
                            error = R.string.pin_invalid
                            return@PinChallengeContent
                        }
                        error = 0
                        busy = true
                        scope.launch {
                            when (AppLock.unlock(activity, pin)) {
                                PinResult.SUCCESS -> Unit
                                PinResult.WRONG -> error = R.string.pin_wrong
                                PinResult.ERROR -> error = R.string.pin_error
                                PinResult.WAIT -> Unit
                            }
                            wait = AppLock.remainingSeconds()
                            busy = false
                            onFinished()
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun PinSettingsScreen(activity: PinSettingsActivity) {
    val scope = rememberCoroutineScope()
    var step by remember {
        mutableStateOf(
            when {
                !AppLock.enabled -> PinSettingsStep.SETUP
                AppLock.isSettingsAuthorized(activity) -> PinSettingsStep.OVERVIEW
                else -> PinSettingsStep.VERIFY
            }
        )
    }
    var options by remember { mutableStateOf(AppLock.options) }
    var isNumericPin by remember { mutableStateOf(AppLock.isNumericPin) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(0) }
    var wait by remember { mutableStateOf(AppLock.remainingSeconds()) }
    WaitTicker(wait) { wait = it }

    when (step) {
        PinSettingsStep.VERIFY -> {
            ListScaffold(
                title = stringResource(R.string.pin_title),
                onBack = { activity.finish() },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    PinChallengeContent(
                        title = stringResource(R.string.pin_enter_current),
                        submitLabel = stringResource(R.string.pin_continue),
                        isNumericPin = isNumericPin,
                        showHeaderIcon = false,
                        showCancel = false,
                        busy = busy,
                        wait = wait,
                        errorRes = error,
                        onClearError = { error = 0 },
                        onCancel = { activity.finish() },
                        onSubmit = { pin, onFinished ->
                            if (busy || wait > 0) return@PinChallengeContent
                            if (!PinPolicy.valid(pin)) {
                                error = R.string.pin_invalid
                                return@PinChallengeContent
                            }
                            error = 0
                            busy = true
                            scope.launch {
                                when (AppLock.verifyForSettings(activity, pin)) {
                                    PinResult.SUCCESS -> {
                                        options = AppLock.options
                                        isNumericPin = AppLock.isNumericPin
                                        step = PinSettingsStep.OVERVIEW
                                    }
                                    PinResult.WRONG -> error = R.string.pin_wrong
                                    PinResult.ERROR -> error = R.string.pin_error
                                    PinResult.WAIT -> Unit
                                }
                                wait = AppLock.remainingSeconds()
                                busy = false
                                onFinished()
                            }
                        },
                    )
                }
            }
        }

        PinSettingsStep.OVERVIEW -> {
            var showTimeoutDialog by remember { mutableStateOf(false) }
            var showDisableDialog by remember { mutableStateOf(false) }

            fun applyOptions(nextOptions: LockOptions) {
                if (busy) return
                error = 0
                busy = true
                scope.launch {
                    when (AppLock.updateOptions(activity, nextOptions)) {
                        PinResult.SUCCESS -> options = AppLock.options
                        else -> error = R.string.pin_error
                    }
                    busy = false
                }
            }

            ListScaffold(
                title = stringResource(R.string.pin_title),
                onBack = { activity.finish() },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SettingsSectionHeader(stringResource(R.string.pin_section_timing))

                    // Lock on screen off
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .clickable(
                                enabled = !busy,
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                            ) {
                                applyOptions(options.copy(screenOff = !options.screenOff))
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.pin_sleep),
                                fontSize = 16.sp,
                                color = MaterialTheme.colors.onBackground,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.pin_sleep_summary),
                                fontSize = 13.sp,
                                color = MaterialTheme.colors.onBackground.copy(alpha = 0.75f),
                            )
                        }
                        Switch(
                            checked = options.screenOff,
                            onCheckedChange = { checked ->
                                applyOptions(options.copy(screenOff = checked))
                            },
                            enabled = !busy,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colors.primary,
                                uncheckedThumbColor = Color.Gray,
                                uncheckedTrackColor = Color.Gray,
                                checkedTrackColor = MaterialTheme.colors.primary,
                            ),
                        )
                    }

                    HorizontalSeparator()

                    // Background relock timeout
                    SettingsActionRow(
                        title = stringResource(R.string.pin_timeout),
                        subtitle = timeoutText(options.minutes),
                        enabled = !busy,
                        showChevron = true,
                        onClick = { showTimeoutDialog = true },
                    )

                    Spacer(Modifier.height(20.dp))
                    SettingsSectionHeader(stringResource(R.string.pin_section_manage))

                    // Change PIN
                    SettingsActionRow(
                        title = stringResource(R.string.pin_change),
                        subtitle = stringResource(
                            if (isNumericPin) R.string.pin_type_numeric else R.string.pin_type_alphanumeric
                        ),
                        enabled = !busy,
                        showChevron = true,
                        onClick = {
                            error = 0
                            step = PinSettingsStep.CHANGE_PIN
                        },
                    )

                    HorizontalSeparator()

                    // Disable PIN
                    SettingsActionRow(
                        title = stringResource(R.string.pin_disable),
                        subtitle = stringResource(R.string.pin_disable_summary),
                        enabled = !busy,
                        showChevron = false,
                        onClick = { showDisableDialog = true },
                    )

                    if (error != 0) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = stringResource(error),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colors.onBackground,
                        )
                    }
                }
            }

            if (showTimeoutDialog) {
                TimeoutPickerDialog(
                    selectedMinutes = options.minutes,
                    onDismiss = { showTimeoutDialog = false },
                    onSelect = { minutes ->
                        showTimeoutDialog = false
                        if (minutes != options.minutes) {
                            applyOptions(options.copy(minutes = minutes))
                        }
                    },
                )
            }

            if (showDisableDialog) {
                ConfirmDisablePinDialog(
                    busy = busy,
                    onDismiss = { showDisableDialog = false },
                    onConfirm = {
                        showDisableDialog = false
                        if (busy) return@ConfirmDisablePinDialog
                        error = 0
                        busy = true
                        scope.launch {
                            when (AppLock.disablePin(activity)) {
                                PinResult.SUCCESS -> {
                                    EBToast.show(activity, R.string.pin_disabled_toast)
                                    activity.finish()
                                }
                                else -> {
                                    error = R.string.pin_error
                                    busy = false
                                }
                            }
                        }
                    },
                )
            }
        }

        PinSettingsStep.SETUP -> {
            PinCreateForm(
                screenTitle = stringResource(R.string.pin_title),
                submitLabel = stringResource(R.string.pin_enable),
                busy = busy,
                errorRes = error,
                onClearError = { error = 0 },
                onBack = { activity.finish() },
                onSubmit = { newPin ->
                    if (busy) return@PinCreateForm
                    error = 0
                    busy = true
                    scope.launch {
                        when (AppLock.enablePin(activity, newPin, LockOptions())) {
                            PinResult.SUCCESS -> {
                                options = AppLock.options
                                isNumericPin = AppLock.isNumericPin
                                EBToast.show(activity, R.string.pin_enabled_toast)
                                step = PinSettingsStep.OVERVIEW
                            }
                            else -> error = R.string.pin_error
                        }
                        busy = false
                    }
                },
            )
        }

        PinSettingsStep.CHANGE_PIN -> {
            BackHandler(enabled = !busy) {
                error = 0
                step = PinSettingsStep.OVERVIEW
            }
            PinCreateForm(
                screenTitle = stringResource(R.string.pin_change),
                submitLabel = stringResource(R.string.pin_change),
                busy = busy,
                errorRes = error,
                onClearError = { error = 0 },
                onBack = {
                    if (!busy) {
                        error = 0
                        step = PinSettingsStep.OVERVIEW
                    }
                },
                onSubmit = { newPin ->
                    if (busy) return@PinCreateForm
                    error = 0
                    busy = true
                    scope.launch {
                        when (AppLock.changePin(activity, newPin)) {
                            PinResult.SUCCESS -> {
                                isNumericPin = AppLock.isNumericPin
                                EBToast.show(activity, R.string.pin_changed_toast)
                                step = PinSettingsStep.OVERVIEW
                            }
                            else -> error = R.string.pin_error
                        }
                        busy = false
                    }
                },
            )
        }
    }
}

@Composable
private fun WaitTicker(wait: Long, onUpdate: (Long) -> Unit) {
    LaunchedEffect(wait) {
        if (wait > 0) {
            delay(1000)
            onUpdate(AppLock.remainingSeconds())
        }
    }
}

@Composable
private fun SettingsSectionHeader(text: String) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colors.primary,
        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                color = MaterialTheme.colors.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                fontSize = 13.sp,
                color = MaterialTheme.colors.onBackground.copy(alpha = 0.75f),
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colors.onBackground,
            )
        }
    }
}

@Composable
private fun TimeoutPickerDialog(
    selectedMinutes: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        ThemedDialogWindowFrame()
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.pin_timeout),
                style = MaterialTheme.typography.h6,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colors.onBackground,
            )
            Spacer(Modifier.height(12.dp))
            HorizontalSeparator()
            Spacer(Modifier.height(8.dp))
            for (minutes in listOf(0, 1, 5, 15, 30, 60)) {
                val selected = minutes == selectedMinutes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .then(if (selected) Modifier.ebItemFrame(widthOverride = 2.dp) else Modifier)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { onSelect(minutes) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = null,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = MaterialTheme.colors.primary,
                            unselectedColor = MaterialTheme.colors.onBackground,
                        ),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = timeoutText(minutes),
                        fontSize = 16.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = MaterialTheme.colors.onBackground,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(android.R.string.cancel),
                        color = MaterialTheme.colors.onBackground,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmDisablePinDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        ThemedDialogWindowFrame()
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.pin_disable),
                style = MaterialTheme.typography.h6,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colors.onBackground,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.pin_disable_confirm),
                fontSize = 15.sp,
                color = MaterialTheme.colors.onBackground,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss, enabled = !busy) {
                    Text(
                        text = stringResource(android.R.string.cancel),
                        color = MaterialTheme.colors.onBackground,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onConfirm, enabled = !busy) {
                    Text(stringResource(R.string.pin_disable_action))
                }
            }
        }
    }
}

@Composable
private fun PinCreateForm(
    screenTitle: String,
    submitLabel: String,
    busy: Boolean,
    errorRes: Int,
    onClearError: () -> Unit,
    onBack: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    // Deliberately keep all PIN fields out of saved state, including on rotation.
    var newPin by remember { mutableStateOf("") }
    var repeatPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf(0) }
    val displayError = if (localError != 0) localError else errorRes

    fun validateAndSubmit() {
        if (busy) return
        localError = when {
            !PinPolicy.valid(newPin) -> R.string.pin_invalid
            newPin != repeatPin -> R.string.pin_mismatch
            else -> 0
        }
        if (localError != 0) return
        onSubmit(newPin)
    }

    ListScaffold(
        title = screenTitle,
        onBack = onBack,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.pin_format),
                    fontSize = 14.sp,
                    color = MaterialTheme.colors.onBackground,
                )
                PinOutlinedTextField(
                    labelRes = R.string.pin_new,
                    value = newPin,
                    onValueChange = {
                        newPin = it
                        localError = 0
                        onClearError()
                    },
                    enabled = !busy,
                    numericOnly = false,
                    onDone = null,
                )
                PinOutlinedTextField(
                    labelRes = R.string.pin_repeat,
                    value = repeatPin,
                    onValueChange = {
                        repeatPin = it
                        localError = 0
                        onClearError()
                    },
                    enabled = !busy,
                    numericOnly = false,
                    onDone = { validateAndSubmit() },
                )
                if (displayError != 0) {
                    Text(
                        text = stringResource(displayError),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colors.onBackground,
                    )
                }
                Button(
                    onClick = { validateAndSubmit() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    enabled = !busy && newPin.isNotEmpty() && repeatPin.isNotEmpty(),
                    shape = themedItemShape(),
                ) {
                    Text(
                        text = if (busy) stringResource(R.string.pin_busy) else submitLabel,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun PinChallengeContent(
    title: String,
    submitLabel: String,
    isNumericPin: Boolean,
    showHeaderIcon: Boolean,
    showCancel: Boolean,
    busy: Boolean,
    wait: Long,
    errorRes: Int,
    onClearError: () -> Unit,
    onCancel: () -> Unit,
    onSubmit: (pin: String, onFinished: () -> Unit) -> Unit,
) {
    // Deliberately keep PIN state out of saved state, including on rotation.
    var pin by remember { mutableStateOf("") }
    var useIme by remember { mutableStateOf(false) }
    var showPin by remember { mutableStateOf(false) }
    var shiftMode by remember { mutableStateOf(ShiftMode.OFF) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val inputEnabled = !busy && wait == 0L
    val canSubmit = inputEnabled && pin.length >= PinPolicy.MIN_LENGTH

    fun appendChar(ch: Char) {
        if (!inputEnabled || pin.length >= PinPolicy.MAX_LENGTH) return
        pin += ch
        onClearError()
        if (shiftMode == ShiftMode.ONCE && ch.isLetter()) {
            shiftMode = ShiftMode.OFF
        }
    }

    fun deleteLast() {
        if (!inputEnabled || pin.isEmpty()) return
        pin = pin.dropLast(1)
        onClearError()
    }

    fun clearAll() {
        if (!inputEnabled || pin.isEmpty()) return
        pin = ""
        onClearError()
    }

    fun triggerSubmit() {
        if (!inputEnabled) return
        val candidate = pin
        onSubmit(candidate) {
            pin = ""
            showPin = false
            shiftMode = ShiftMode.OFF
        }
    }

    val keypadMaxWidth = if (isNumericPin) 520.dp else 660.dp
    val displayMaxWidth = if (isNumericPin) 520.dp else 580.dp

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val roomy = maxHeight >= 720.dp
        val numericKeyHeight = if (roomy) 92.dp else 68.dp
        val alphaKeyHeight = if (roomy) 72.dp else 56.dp
        val alphaRowGap = if (roomy) 10.dp else 8.dp

        Column(
            modifier = Modifier
                .widthIn(max = if (useIme) 480.dp else keypadMaxWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .onPreviewKeyEvent { event ->
                    if (useIme || event.type != KeyEventType.KeyDown || !inputEnabled) {
                        return@onPreviewKeyEvent false
                    }
                    when (event.key) {
                        Key.Backspace -> {
                            deleteLast()
                            true
                        }
                        Key.Enter, Key.NumPadEnter -> {
                            if (canSubmit) triggerSubmit()
                            true
                        }
                        else -> {
                            val cp = event.utf16CodePoint
                            val ch = if (cp in 0x30..0x39 || (!isNumericPin && (cp in 0x41..0x5A || cp in 0x61..0x7A))) {
                                cp.toChar()
                            } else null
                            if (ch != null) {
                                appendChar(ch)
                                true
                            } else false
                        }
                    }
                }
                .padding(horizontal = if (isNumericPin || useIme) 20.dp else 8.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (showHeaderIcon) {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_app_lock),
                    contentDescription = null,
                    tint = MaterialTheme.colors.onBackground,
                    modifier = Modifier.size(if (roomy) 36.dp else 28.dp),
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.h5,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colors.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(if (roomy) 18.dp else 12.dp))

            if (!useIme) {
                PinDisplayBox(
                    pin = pin,
                    showPin = showPin,
                    onToggleShow = { showPin = !showPin },
                    modifier = Modifier
                        .widthIn(max = displayMaxWidth)
                        .fillMaxWidth(),
                )
                PinStatusLine(busy = busy, wait = wait, errorRes = errorRes)

                if (isNumericPin) {
                    NumericKeypad(
                        enabled = inputEnabled,
                        canSubmit = canSubmit,
                        submitContentDescription = submitLabel,
                        keyHeight = numericKeyHeight,
                        onDigit = ::appendChar,
                        onBackspace = ::deleteLast,
                        onClearAll = ::clearAll,
                        onSubmit = ::triggerSubmit,
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .fillMaxWidth(),
                    )
                } else {
                    AlphanumericKeypad(
                        enabled = inputEnabled,
                        shiftMode = shiftMode,
                        keyHeight = alphaKeyHeight,
                        rowGap = alphaRowGap,
                        onToggleShift = {
                            shiftMode = when (shiftMode) {
                                ShiftMode.OFF -> ShiftMode.ONCE
                                ShiftMode.ONCE -> ShiftMode.LOCKED
                                ShiftMode.LOCKED -> ShiftMode.OFF
                            }
                        },
                        onChar = ::appendChar,
                        onBackspace = ::deleteLast,
                        onClearAll = ::clearAll,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(if (roomy) 16.dp else 12.dp))
                    Button(
                        onClick = ::triggerSubmit,
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .fillMaxWidth()
                            .height(if (roomy) 60.dp else 50.dp),
                        enabled = canSubmit,
                        shape = themedItemShape(),
                    ) {
                        Text(
                            text = if (busy) stringResource(R.string.pin_busy) else submitLabel,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            } else {
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
                PinOutlinedTextField(
                    labelRes = R.string.pin_current,
                    value = pin,
                    onValueChange = {
                        pin = it
                        onClearError()
                    },
                    enabled = inputEnabled,
                    numericOnly = isNumericPin,
                    onDone = { triggerSubmit() },
                    modifier = Modifier.focusRequester(focusRequester),
                )
                PinStatusLine(busy = busy, wait = wait, errorRes = errorRes)
                Button(
                    onClick = ::triggerSubmit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    enabled = canSubmit,
                    shape = themedItemShape(),
                ) {
                    Text(
                        text = if (busy) stringResource(R.string.pin_busy) else submitLabel,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            Spacer(Modifier.height(if (roomy) 16.dp else 10.dp))
            Row(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(),
                horizontalArrangement = if (showCancel) Arrangement.SpaceBetween else Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showCancel) {
                    TextButton(onClick = onCancel, enabled = !busy) {
                        Text(
                            text = stringResource(android.R.string.cancel),
                            fontSize = 15.sp,
                            color = MaterialTheme.colors.onBackground,
                        )
                    }
                }
                TextButton(
                    onClick = {
                        val next = !useIme
                        useIme = next
                        if (!next) keyboardController?.hide()
                    },
                    enabled = !busy,
                ) {
                    Icon(
                        imageVector = if (useIme) Icons.Filled.Dialpad else Icons.Filled.Keyboard,
                        contentDescription = null,
                        tint = MaterialTheme.colors.onBackground,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (useIme) R.string.pin_use_keypad else R.string.pin_use_ime),
                        fontSize = 15.sp,
                        color = MaterialTheme.colors.onBackground,
                    )
                }
            }
        }
    }
}

@Composable
private fun PinDisplayBox(
    pin: String,
    showPin: Boolean,
    onToggleShow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(pin.length) {
        scrollState.scrollTo(scrollState.maxValue)
    }
    val shape = themedItemShape()
    Row(
        modifier = modifier
            .height(64.dp)
            .background(MaterialTheme.colors.background, shape)
            .border(2.dp, MaterialTheme.colors.primary, shape)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(48.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scrollState),
            contentAlignment = Alignment.Center,
        ) {
            if (pin.isEmpty()) {
                Text(
                    text = stringResource(R.string.pin_input_placeholder),
                    fontSize = 17.sp,
                    color = MaterialTheme.colors.onBackground.copy(alpha = 0.55f),
                    maxLines = 1,
                )
            } else {
                Text(
                    text = if (showPin) pin else "●".repeat(pin.length),
                    fontSize = if (showPin) 24.sp else 22.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = when {
                        showPin -> 2.sp
                        pin.length <= 10 -> 8.sp
                        else -> 4.sp
                    },
                    color = MaterialTheme.colors.onBackground,
                    maxLines = 1,
                )
            }
        }
        IconButton(
            onClick = onToggleShow,
            modifier = Modifier.size(48.dp),
            enabled = pin.isNotEmpty(),
        ) {
            if (pin.isNotEmpty()) {
                Icon(
                    imageVector = if (showPin) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = stringResource(
                        if (showPin) R.string.pin_hide else R.string.pin_show
                    ),
                    tint = MaterialTheme.colors.onBackground,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun PinStatusLine(busy: Boolean, wait: Long, errorRes: Int) {
    val text = when {
        wait > 0 -> stringResource(R.string.pin_wait, wait)
        busy -> stringResource(R.string.pin_busy)
        errorRes != 0 -> stringResource(errorRes)
        else -> ""
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (text.isNotEmpty()) {
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colors.onBackground,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun NumericKeypad(
    enabled: Boolean,
    canSubmit: Boolean,
    submitContentDescription: String,
    keyHeight: Dp,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClearAll: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        listOf("123", "456", "789").forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                row.forEach { digit ->
                    KeypadButton(
                        enabled = enabled,
                        cornerDp = 12,
                        borderDp = 2f,
                        onClick = { onDigit(digit) },
                        modifier = Modifier
                            .weight(1f)
                            .height(keyHeight),
                    ) { contentColor ->
                        Text(
                            text = digit.toString(),
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Medium,
                            color = contentColor,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            KeypadButton(
                enabled = enabled,
                cornerDp = 12,
                borderDp = 2f,
                onClick = onBackspace,
                onLongClick = onClearAll,
                modifier = Modifier
                    .weight(1f)
                    .height(keyHeight),
            ) { contentColor ->
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                    contentDescription = stringResource(R.string.pin_backspace),
                    tint = contentColor,
                    modifier = Modifier.size(34.dp),
                )
            }
            KeypadButton(
                enabled = enabled,
                cornerDp = 12,
                borderDp = 2f,
                onClick = { onDigit('0') },
                modifier = Modifier
                    .weight(1f)
                    .height(keyHeight),
            ) { contentColor ->
                Text(
                    text = "0",
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Medium,
                    color = contentColor,
                )
            }
            KeypadButton(
                enabled = canSubmit,
                emphasized = canSubmit,
                cornerDp = 12,
                borderDp = 2f,
                onClick = onSubmit,
                modifier = Modifier
                    .weight(1f)
                    .height(keyHeight),
            ) { contentColor ->
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = submitContentDescription,
                    tint = contentColor,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
    }
}

@Composable
private fun AlphanumericKeypad(
    enabled: Boolean,
    shiftMode: ShiftMode,
    keyHeight: Dp,
    rowGap: Dp,
    onToggleShift: () -> Unit,
    onChar: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val upper = shiftMode != ShiftMode.OFF
    val row1 = "1234567890"
    val row2 = if (upper) "QWERTYUIOP" else "qwertyuiop"
    val row3 = if (upper) "ASDFGHJKL" else "asdfghjkl"
    val row4 = if (upper) "ZXCVBNM" else "zxcvbnm"

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        AlphanumericRow(chars = row1, keyHeight = keyHeight, enabled = enabled, onChar = onChar)
        AlphanumericRow(chars = row2, keyHeight = keyHeight, enabled = enabled, onChar = onChar)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Spacer(Modifier.weight(0.45f))
            row3.forEach { ch ->
                SmallKeyButton(ch = ch, keyHeight = keyHeight, enabled = enabled, onClick = { onChar(ch) })
            }
            Spacer(Modifier.weight(0.45f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KeypadButton(
                enabled = enabled,
                emphasized = shiftMode != ShiftMode.OFF,
                cornerDp = 8,
                borderDp = 1.5f,
                onClick = onToggleShift,
                modifier = Modifier
                    .weight(1.45f)
                    .height(keyHeight),
            ) { contentColor ->
                Icon(
                    imageVector = if (shiftMode == ShiftMode.LOCKED) {
                        Icons.Filled.KeyboardCapslock
                    } else {
                        Icons.Filled.ArrowUpward
                    },
                    contentDescription = stringResource(R.string.pin_shift),
                    tint = contentColor,
                    modifier = Modifier.size(28.dp),
                )
            }
            row4.forEach { ch ->
                SmallKeyButton(ch = ch, keyHeight = keyHeight, enabled = enabled, onClick = { onChar(ch) })
            }
            KeypadButton(
                enabled = enabled,
                cornerDp = 8,
                borderDp = 1.5f,
                onClick = onBackspace,
                onLongClick = onClearAll,
                modifier = Modifier
                    .weight(1.45f)
                    .height(keyHeight),
            ) { contentColor ->
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                    contentDescription = stringResource(R.string.pin_backspace),
                    tint = contentColor,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

@Composable
private fun AlphanumericRow(
    chars: String,
    keyHeight: Dp,
    enabled: Boolean,
    onChar: (Char) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        chars.forEach { ch ->
            SmallKeyButton(ch = ch, keyHeight = keyHeight, enabled = enabled, onClick = { onChar(ch) })
        }
    }
}

@Composable
private fun RowScope.SmallKeyButton(
    ch: Char,
    keyHeight: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    KeypadButton(
        enabled = enabled,
        cornerDp = 8,
        borderDp = 1.5f,
        onClick = onClick,
        modifier = Modifier
            .weight(1f)
            .height(keyHeight),
    ) { contentColor ->
        Text(
            text = ch.toString(),
            fontSize = 24.sp,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeypadButton(
    enabled: Boolean,
    emphasized: Boolean = false,
    cornerDp: Int = 8,
    borderDp: Float = 1.5f,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val inverted = enabled && (pressed xor emphasized)
    val bgColor = if (inverted) MaterialTheme.colors.primary else MaterialTheme.colors.background
    val borderColor = if (enabled) {
        MaterialTheme.colors.primary
    } else {
        MaterialTheme.colors.onBackground.copy(alpha = 0.3f)
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colors.onBackground.copy(alpha = 0.35f)
        inverted -> MaterialTheme.colors.onPrimary
        else -> MaterialTheme.colors.onBackground
    }
    val shape = RoundedCornerShape(cornerDp.dp)

    Box(
        modifier = modifier
            .background(bgColor, shape)
            .border(borderDp.dp, borderColor, shape)
            .combinedClickable(
                enabled = enabled,
                indication = null,
                interactionSource = interactionSource,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        content(contentColor)
    }
}

@Composable
private fun timeoutText(minutes: Int) = if (minutes == 0) stringResource(R.string.pin_off)
else stringResource(R.string.pin_minutes, minutes)

@Composable
private fun PinOutlinedTextField(
    labelRes: Int,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    numericOnly: Boolean,
    onDone: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var showText by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= PinPolicy.MAX_LENGTH) onValueChange(it) },
        modifier = modifier.fillMaxWidth(),
        label = { Text(stringResource(labelRes)) },
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (showText) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { showText = !showText }) {
                    Icon(
                        imageVector = if (showText) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(
                            if (showText) R.string.pin_hide else R.string.pin_show
                        ),
                        tint = MaterialTheme.colors.onBackground,
                    )
                }
            }
        },
        colors = TextFieldDefaults.outlinedTextFieldColors(
            textColor = MaterialTheme.colors.onBackground,
            cursorColor = MaterialTheme.colors.primary,
            focusedBorderColor = MaterialTheme.colors.primary,
            unfocusedBorderColor = MaterialTheme.colors.onBackground.copy(alpha = 0.7f),
            focusedLabelColor = MaterialTheme.colors.primary,
            unfocusedLabelColor = MaterialTheme.colors.onBackground.copy(alpha = 0.8f),
        ),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numericOnly) KeyboardType.NumberPassword else KeyboardType.Password,
            imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
    )
}
