package com.boppi.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.boppi.app.data.BoppiAuth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AccountPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(BoppiAuth.configured) }
    var email by remember { mutableStateOf<String?>(null) }
    var signedIn by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (BoppiAuth.configured) {
            BoppiAuth.client.auth.awaitInitialization()
            BoppiAuth.client.auth.sessionStatus.collect { status ->
                if (status !is SessionStatus.Authenticated && status !is SessionStatus.NotAuthenticated) return@collect
                val user = BoppiAuth.client.auth.currentUserOrNull()
                signedIn = user != null
                email = user?.email
                restoring = false
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        Text("ACCOUNT", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(
            when {
                !BoppiAuth.configured -> "Account services need configuration in this build."
                restoring -> "Restoring your account…"
                signedIn -> email ?: "Signed in with Google"
                else -> "Sign in to start your personal library."
            },
            Modifier.padding(top = 8.dp)
        )
        if (BoppiAuth.configured) {
            val action: () -> Unit = {
                busy = true
                message = null
                scope.launch {
                    try {
                        if (signedIn) BoppiAuth.signOut(context) else BoppiAuth.signIn(context)
                    } catch (_: GetCredentialCancellationException) {
                        message = "Sign-in cancelled. You can try again."
                    } catch (_: NoCredentialException) {
                        message = "No Google account is available. Add an account on this phone and try again."
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        message = "Account connection failed. Check your connection and try again."
                    } finally {
                        busy = false
                    }
                }
            }
            if (signedIn) {
                OutlinedButton(onClick = action, enabled = !busy && !restoring) {
                    Text(if (busy) "Signing out…" else "Sign out")
                }
            } else {
                Button(onClick = action, enabled = !busy && !restoring) {
                    Text(if (busy) "Connecting…" else "Sign in with Google")
                }
            }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
