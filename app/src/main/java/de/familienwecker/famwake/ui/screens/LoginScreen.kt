package de.familienwecker.famwake.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import de.familienwecker.famwake.ui.theme.LocalDarkTheme
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import de.familienwecker.famwake.R
import de.familienwecker.famwake.ui.viewmodel.AuthViewModel
import de.familienwecker.famwake.ui.viewmodel.FamilyViewModel
import android.content.Intent
import de.familienwecker.famwake.ui.util.UiText
import de.familienwecker.famwake.util.findActivity
import de.familienwecker.famwake.ui.components.bounceClick
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.BackHandler
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.core.net.toUri

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LoginScreen(
    authViewModel: AuthViewModel,
    familyViewModel: FamilyViewModel,
    onNavigateBack: () -> Unit,
    onLoginSuccess: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isRegistering by remember { mutableStateOf(false) }

    val authState by authViewModel.authState.collectAsStateWithLifecycle()

    LaunchedEffect(authState) {
        if (authState is AuthViewModel.AuthState.Authenticated) {
            val user = (authState as AuthViewModel.AuthState.Authenticated).user
            if (!user.isAnonymous) {
                onLoginSuccess()
            }
        }
    }

    val themePreference by familyViewModel.themePreference.collectAsStateWithLifecycle()
    val isDarkTheme = when (themePreference) {
        "dark" -> true
        "light" -> false
        else -> LocalDarkTheme.current
    }

    val backgroundGradient = androidx.compose.ui.graphics.Brush.verticalGradient(
        colors = if (isDarkTheme) {
            listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.background)
        } else {
            listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), MaterialTheme.colorScheme.background)
        }
    )

    Box(modifier = Modifier
        .fillMaxSize()
        .background(backgroundGradient)
        // Tastatur schließen, wenn der User außerhalb eines Feldes tippt
        .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            @OptIn(ExperimentalMaterial3Api::class)
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back_desc))
                    }
                },
                title = {
                    Text(
                        buildAnnotatedString {
                            val appShortName = stringResource(R.string.app_name_short)
                            val prefix = stringResource(R.string.app_name_brand_prefix)
                            val suffix = appShortName.removePrefix(prefix).trim()
                            withStyle(style = SpanStyle(fontWeight = FontWeight.ExtraBold)) {
                                append(prefix)
                            }
                            if (suffix.isNotEmpty()) {
                                withStyle(style = SpanStyle(fontWeight = FontWeight.Normal)) {
                                    append(" $suffix")
                                }
                            }
                        }
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    // Tonal statt Shadow-Elevation: kein Schatten, Farbe differenziert
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isDarkTheme) 0.dp else 2.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isDarkTheme) MaterialTheme.colorScheme.surfaceContainerHigh
                                         else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {

                        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text(stringResource(R.string.email_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }
                            ),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                // Semantics-basiertes Autofill (M3-Nachfolger von AutofillNode)
                                .semantics { contentType = ContentType.EmailAddress }
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.password_label)) },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                val image = if (passwordVisible)
                                    Icons.Filled.Visibility
                                else Icons.Filled.VisibilityOff

                                val description = if (passwordVisible) stringResource(R.string.password_hide) else stringResource(R.string.password_show)

                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(imageVector = image, contentDescription = description)
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                onDone = {
                                    focusManager.clearFocus()
                                    if (email.isNotBlank() && password.isNotBlank()) {
                                        if (isRegistering) {
                                            authViewModel.register(email, password)
                                        } else {
                                            authViewModel.login(email, password)
                                        }
                                    }
                                }
                            ),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                // Semantics-basiertes Autofill (M3-Nachfolger von AutofillNode)
                                .semantics { contentType = ContentType.Password }
                        )

                        Spacer(modifier = Modifier.height(24.dp))

                        if (authState is AuthViewModel.AuthState.AwaitingEmailVerification) {
                            val userEmail = remember { authViewModel.currentUserEmail ?: email }

                            Text(
                                text = stringResource(R.string.login_verify_email_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.login_verify_email_text, userEmail),
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = { authViewModel.checkEmailVerified() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.login_verify_email_confirm))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = { authViewModel.resendVerificationEmail() }) {
                                Text(stringResource(R.string.login_verify_email_resend))
                            }
                            TextButton(onClick = {
                                authViewModel.logout()
                                isRegistering = true
                            }) {
                                Text(
                                    stringResource(R.string.cancel_button),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        } else {
                            val loginInteractionSource = remember { MutableInteractionSource() }
                            val isAuthLoading = authState is AuthViewModel.AuthState.Loading

                            Button(
                                onClick = {
                                    if (isRegistering) {
                                        authViewModel.register(email, password)
                                    } else {
                                        authViewModel.login(email, password)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                                    disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                ),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .bounceClick(loginInteractionSource),
                                interactionSource = loginInteractionSource,
                                enabled = email.isNotBlank() && password.isNotBlank() && !isAuthLoading
                            ) {
                                if (isAuthLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Text(
                                        text = if (isRegistering) stringResource(R.string.register_button) else stringResource(R.string.login_button),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }

                            if (isRegistering) {
                                Spacer(modifier = Modifier.height(16.dp))
                                val termsOfUse = stringResource(R.string.registration_terms_of_use)
                                val privacyPolicy = stringResource(R.string.registration_privacy_policy)
                                val disclaimer = stringResource(R.string.registration_disclaimer, termsOfUse, privacyPolicy)
                                
                                val linkColor = MaterialTheme.colorScheme.primary
                                val termsUrl = stringResource(R.string.settings_terms_of_use_url)
                                val privacyUrl = stringResource(R.string.settings_privacy_policy_url)

                                val annotatedString = buildAnnotatedString {
                                    val termsStart = disclaimer.indexOf(termsOfUse)
                                    val privacyStart = disclaimer.indexOf(privacyPolicy)

                                    append(disclaimer)

                                    if (termsStart != -1) {
                                        addLink(
                                            url = LinkAnnotation.Url(
                                                url = termsUrl,
                                                // Linkfarbe explizit gesetzt, da der System-Default
                                                // den onSurfaceVariant-Kontext ignoriert
                                                styles = TextLinkStyles(
                                                    style = SpanStyle(
                                                        color = linkColor,
                                                        fontWeight = FontWeight.Bold,
                                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                                                    )
                                                )
                                            ),
                                            start = termsStart,
                                            end = termsStart + termsOfUse.length
                                        )
                                    }

                                    if (privacyStart != -1) {
                                        addLink(
                                            url = LinkAnnotation.Url(
                                                url = privacyUrl,
                                                styles = TextLinkStyles(
                                                    style = SpanStyle(
                                                        color = linkColor,
                                                        fontWeight = FontWeight.Bold,
                                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                                                    )
                                                )
                                            ),
                                            start = privacyStart,
                                            end = privacyStart + privacyPolicy.length
                                        )
                                    }
                                }

                                // LinkAnnotation.Url öffnet URLs automatisch – kein onClick-Handler nötig
                                Text(
                                    text = annotatedString,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            } else {
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(
                                    onClick = { authViewModel.resetPassword(email) },
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.primary
                                    )
                                ) {
                                    Text(
                                        text = stringResource(R.string.login_forgot_password),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            OutlinedButton(
                                onClick = { isRegistering = !isRegistering },
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.fillMaxWidth().height(56.dp)
                            ) {
                                Text(
                                    if (isRegistering) stringResource(R.string.already_have_account)
                                    else stringResource(R.string.no_account),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            // Google Sign-In – der Flow läuft vollständig im ViewModel
                            val googleInteractionSource = remember { MutableInteractionSource() }
                            Button(
                                onClick = { authViewModel.signInWithGoogle(context) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = de.familienwecker.famwake.ui.theme.GoogleButtonText
                                ),
                                border = androidx.compose.foundation.BorderStroke(0.5.dp, de.familienwecker.famwake.ui.theme.GoogleButtonBorder),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .bounceClick(googleInteractionSource),
                                interactionSource = googleInteractionSource
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_google),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = Color.Unspecified
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.login_with_google),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)
                                )
                            }
                        }

                        if (authState is AuthViewModel.AuthState.Error) {
                            Spacer(modifier = Modifier.height(16.dp))
                            val errorUiText = (authState as AuthViewModel.AuthState.Error).message

                            val isEmailNotVerified = (errorUiText is UiText.DynamicString && errorUiText.value == "EMAIL_NOT_VERIFIED") ||
                                                     (errorUiText is UiText.StringResource && errorUiText.resId == R.string.login_verify_email_not_verified)

                            val displayMsg = if (isEmailNotVerified) {
                                stringResource(R.string.login_verify_email_not_verified)
                            } else errorUiText.asString()
                            de.familienwecker.famwake.ui.components.FamWakeBanner(
                                text = displayMsg,
                                severity = de.familienwecker.famwake.ui.components.FamWakeBannerSeverity.Error,
                                isDarkTheme = isDarkTheme,
                                onDismiss = { authViewModel.clearError() }
                            )
                            if (isEmailNotVerified) {
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = { authViewModel.resendVerificationEmail() }) {
                                    Text(stringResource(R.string.login_verify_email_resend))
                                }
                            }
                        }

                        if (authState is AuthViewModel.AuthState.PasswordResetSuccess) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.login_password_reset_sent),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
