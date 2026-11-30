package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.documentfile.provider.DocumentFile
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Check
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.example.security.BiometricHelper
import com.example.ui.VaultViewModel
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.ui.theme.BorderSubtleWarm
import com.example.ui.theme.CanvasBgWarm
import com.example.ui.theme.EmeraldSecurity
import com.example.ui.theme.FolderAmber
import com.example.ui.theme.RoseError
import com.example.ui.theme.SurfaceCardWhite
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryMuted

@Composable
fun LockScreen(
    viewModel: VaultViewModel,
    activity: FragmentActivity?
) {
    val isInitialized by viewModel.isVaultInitialized.collectAsState()
    val unlockError by viewModel.unlockError.collectAsState()
    val vaultOwnerName by viewModel.vaultOwnerName.collectAsState()

    val context = LocalContext.current
    var vaultNameInput by remember { mutableStateOf("") }
    var storageOption by remember { mutableStateOf("SAF_TREE") }
    var customTreeUri by remember { mutableStateOf<Uri?>(null) }
    var customFolderName by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var enableBiometrics by remember { mutableStateOf(viewModel.isBiometricAvailable) }
    var isPasswordVisible by remember { mutableStateOf(false) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            customTreeUri = uri
            storageOption = "SAF_TREE"
            val doc = DocumentFile.fromTreeUri(context, uri)
            customFolderName = doc?.name ?: context.getString(R.string.chosen_folder_fallback)
        }
    }

    val biometricPromptTitle = stringResource(R.string.lock_biometric_prompt_title)
    val biometricPromptSubtitle = stringResource(R.string.lock_biometric_prompt_subtitle)
    val biometricUnlockTitle = stringResource(R.string.biometric_unlock_title)
    val biometricNegativeText = stringResource(R.string.biometric_negative_btn)

    // Auto-prompt biometrics if initialized and enabled
    LaunchedEffect(isInitialized, viewModel.isBiometricEnabled) {
        if (isInitialized && viewModel.isBiometricAvailable && viewModel.isBiometricEnabled && activity != null) {
            BiometricHelper.showBiometricPrompt(
                activity = activity,
                title = biometricPromptTitle,
                subtitle = biometricPromptSubtitle,
                negativeButtonText = biometricNegativeText,
                onSuccess = { viewModel.unlockWithBiometric() },
                onError = { /* fallback to password */ }
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasBgWarm)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // LogitNotes Minimalist App Icon Logo
            Surface(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(22.dp)),
                shape = RoundedCornerShape(22.dp),
                color = CanvasBgWarm,
                border = BorderStroke(1.dp, BorderSubtleWarm),
                shadowElevation = 2.dp
            ) {
                Image(
                    painter = painterResource(id = R.drawable.eco_minimal_gem_icon_1791895721804),
                    contentDescription = "LogitNotes Logo",
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "L O G I T N O T E S",
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 4.sp,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondaryMuted
                )
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = if (isInitialized) vaultOwnerName else stringResource(R.string.lock_create_new_vault),
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Normal,
                    fontSize = 32.sp,
                    color = TextPrimaryDark
                ),
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = if (isInitialized)
                    stringResource(R.string.lock_subtitle_unlock)
                else
                    stringResource(R.string.lock_subtitle_setup),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = TextSecondaryMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = SurfaceCardWhite,
                border = BorderStroke(1.dp, BorderSubtleWarm)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (isInitialized) {
                        // UNLOCK SCREEN (Fingerprint / Face / Password)
                        if (viewModel.isBiometricAvailable && viewModel.isBiometricEnabled && activity != null) {
                            Button(
                                onClick = {
                                    BiometricHelper.showBiometricPrompt(
                                        activity = activity,
                                        title = biometricUnlockTitle,
                                        subtitle = biometricPromptSubtitle,
                                        negativeButtonText = biometricNegativeText,
                                        onSuccess = { viewModel.unlockWithBiometric() },
                                        onError = { /* fallback to password */ }
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("biometric_unlock_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TextPrimaryDark,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Fingerprint,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.lock_unlock_biometric_btn),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp
                                    )
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.weight(1f).height(1.dp).background(BorderSubtleWarm))
                                Text(
                                    text = stringResource(R.string.lock_or_password),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondaryMuted
                                )
                                Box(modifier = Modifier.weight(1f).height(1.dp).background(BorderSubtleWarm))
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                        }

                        // Password Input
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                viewModel.clearUnlockError()
                            },
                            label = { Text(stringResource(R.string.lock_master_password_label), color = TextSecondaryMuted) },
                            leadingIcon = {
                                Icon(Icons.Default.Key, contentDescription = null, tint = TextSecondaryMuted)
                            },
                            trailingIcon = {
                                IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                    Icon(
                                        imageVector = if (isPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = stringResource(R.string.lock_show_password_cd),
                                        tint = TextSecondaryMuted
                                    )
                                }
                            },
                            visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (password.isNotEmpty()) {
                                        viewModel.unlockWithPassword(password)
                                    }
                                }
                            ),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("password_input"),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = TextPrimaryDark,
                                unfocusedBorderColor = BorderSubtleWarm
                            )
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = { viewModel.unlockWithPassword(password) },
                            enabled = password.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("unlock_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (viewModel.isBiometricEnabled) CanvasBgWarm else TextPrimaryDark,
                                contentColor = if (viewModel.isBiometricEnabled) TextPrimaryDark else Color.White
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.lock_open_vault_btn),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    } else {
                        // ==========================================
                        // ONBOARDING: CREACIÓN DE LA BÓVEDA
                        // ==========================================

                        // 1. Nombre de la Bóveda
                        OutlinedTextField(
                            value = vaultNameInput,
                            onValueChange = { vaultNameInput = it },
                            label = { Text(stringResource(R.string.lock_vault_name_label), color = TextSecondaryMuted) },
                            placeholder = { Text(stringResource(R.string.lock_vault_name_placeholder)) },
                            leadingIcon = {
                                Icon(Icons.Default.Badge, contentDescription = null, tint = TextSecondaryMuted)
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setup_vault_name_input"),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = TextPrimaryDark,
                                unfocusedBorderColor = BorderSubtleWarm
                            )
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        // 2. Carpeta donde se guardarán las notas (.md)
                        Text(
                            text = stringResource(R.string.lock_notes_folder_label),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Opción 1: Elegir con el Explorador de Archivos
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    storageOption = "SAF_TREE"
                                    folderPickerLauncher.launch(null)
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = if (storageOption == "SAF_TREE") CanvasBgWarm else Color.Transparent,
                            border = BorderStroke(
                                1.5.dp,
                                if (storageOption == "SAF_TREE") TextPrimaryDark else BorderSubtleWarm
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(
                                        selected = storageOption == "SAF_TREE",
                                        onClick = {
                                            storageOption = "SAF_TREE"
                                            if (customTreeUri == null) folderPickerLauncher.launch(null)
                                        },
                                        colors = RadioButtonDefaults.colors(selectedColor = TextPrimaryDark)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.lock_pick_explorer_title),
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = TextPrimaryDark
                                        )
                                        Text(
                                            text = if (customFolderName != null)
                                                stringResource(R.string.lock_selected_folder_prefix, customFolderName!!)
                                            else
                                                stringResource(R.string.lock_pick_explorer_desc),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = if (customFolderName != null) EmeraldSecurity else TextSecondaryMuted,
                                                fontWeight = if (customFolderName != null) FontWeight.Bold else FontWeight.Normal
                                            )
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Button(
                                    onClick = {
                                        storageOption = "SAF_TREE"
                                        folderPickerLauncher.launch(null)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (customFolderName != null) CanvasBgWarm else TextPrimaryDark,
                                        contentColor = if (customFolderName != null) TextPrimaryDark else Color.White
                                    ),
                                    border = if (customFolderName != null) BorderStroke(1.dp, BorderSubtleWarm) else null
                                ) {
                                    Icon(
                                        imageVector = if (customFolderName != null) Icons.Default.Check else Icons.Default.FolderOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(if (customFolderName != null) R.string.lock_change_picked_folder else R.string.lock_open_explorer_btn),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Opción 2: Documentos Predeterminada
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { storageOption = "DOCUMENTS" },
                            shape = RoundedCornerShape(12.dp),
                            color = if (storageOption == "DOCUMENTS") CanvasBgWarm else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (storageOption == "DOCUMENTS") TextPrimaryDark else BorderSubtleWarm
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = storageOption == "DOCUMENTS",
                                    onClick = { storageOption = "DOCUMENTS" },
                                    colors = RadioButtonDefaults.colors(selectedColor = TextPrimaryDark)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.lock_documents_title),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimaryDark
                                    )
                                    Text(
                                        text = stringResource(R.string.lock_documents_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondaryMuted
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Opción 3: Almacenamiento Interno Protegido
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { storageOption = "SANDBOX" },
                            shape = RoundedCornerShape(12.dp),
                            color = if (storageOption == "SANDBOX") CanvasBgWarm else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (storageOption == "SANDBOX") TextPrimaryDark else BorderSubtleWarm
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = storageOption == "SANDBOX",
                                    onClick = { storageOption = "SANDBOX" },
                                    colors = RadioButtonDefaults.colors(selectedColor = TextPrimaryDark)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.lock_sandbox_title),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimaryDark
                                    )
                                    Text(
                                        text = stringResource(R.string.lock_sandbox_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondaryMuted
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // 3. Contraseña Maestra
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                viewModel.clearUnlockError()
                            },
                            label = { Text(stringResource(R.string.lock_master_password_min), color = TextSecondaryMuted) },
                            leadingIcon = {
                                Icon(Icons.Default.Key, contentDescription = null, tint = TextSecondaryMuted)
                            },
                            trailingIcon = {
                                IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                    Icon(
                                        imageVector = if (isPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = stringResource(R.string.lock_show_password_cd),
                                        tint = TextSecondaryMuted
                                    )
                                }
                            },
                            visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setup_password_input"),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = TextPrimaryDark,
                                unfocusedBorderColor = BorderSubtleWarm
                            )
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // 4. Confirmar Contraseña
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = {
                                confirmPassword = it
                                viewModel.clearUnlockError()
                            },
                            label = { Text(stringResource(R.string.lock_confirm_password_label), color = TextSecondaryMuted) },
                            leadingIcon = {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = TextSecondaryMuted)
                            },
                            visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("confirm_password_input"),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = TextPrimaryDark,
                                unfocusedBorderColor = BorderSubtleWarm
                            )
                        )

                        // Password status feedback
                        if (password.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (password.length < 4) {
                                    Text(
                                        text = stringResource(R.string.lock_password_too_short),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = FolderAmber
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.lock_password_valid_length),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondaryMuted
                                    )
                                }

                                if (confirmPassword.isNotEmpty()) {
                                    if (password == confirmPassword) {
                                        Text(
                                            text = stringResource(R.string.lock_passwords_match),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = com.example.ui.theme.EmeraldSecurity
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(R.string.lock_passwords_mismatch),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = RoseError
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.lock_password_tip),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = TextSecondaryMuted,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // 5. Switch Biometría (Huella o Rostro)
                        if (viewModel.isBiometricAvailable) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CanvasBgWarm)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Fingerprint,
                                        contentDescription = null,
                                        tint = TextPrimaryDark,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = stringResource(R.string.lock_biometric_switch_title),
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = TextPrimaryDark
                                        )
                                        Text(
                                            text = stringResource(R.string.lock_biometric_switch_desc),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondaryMuted
                                        )
                                    }
                                }
                                Switch(
                                    checked = enableBiometrics,
                                    onCheckedChange = { enableBiometrics = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = TextPrimaryDark,
                                        checkedTrackColor = FolderAmber
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        val defaultVaultName = stringResource(R.string.default_vault_name)
                        // Botón Crear Bóveda
                        Button(
                            onClick = {
                                if (password == confirmPassword && password.length >= 4) {
                                    val name = vaultNameInput.ifBlank { defaultVaultName }
                                    viewModel.setupVault(
                                        name = name,
                                        password = password,
                                        enableBiometric = enableBiometrics,
                                        storageType = storageOption,
                                        treeUri = if (storageOption == "SAF_TREE") customTreeUri else null
                                    )
                                }
                            },
                            enabled = password.isNotBlank() && password == confirmPassword && password.length >= 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("create_vault_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TextPrimaryDark,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.lock_create_vault_btn),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            )
                        }
                    }

                    // Error Message
                    AnimatedVisibility(visible = unlockError != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = unlockError ?: "",
                            style = MaterialTheme.typography.bodySmall.copy(color = RoseError),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = stringResource(R.string.lock_footer_crypto),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondaryMuted
            )
        }
    }
}
