package com.bonbon.photosorter

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        state = AppState(applicationContext)
        Notifier.createChannel(this)
        DailyWorker.schedule(this)
        Monetize.init(this)
        handleIntent(intent)
        setContent {
            AppTheme { AppRoot(state) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        state.refresh(lifecycleScope)
        Monetize.refreshPurchases()
    }

    /** 알림을 눌러 들어오면 그 날짜 정리 화면으로 바로 이동 */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val raw = intent.getStringExtra(EXTRA_DAY) ?: return
        val day = runCatching { LocalDate.parse(raw) }.getOrNull() ?: return
        intent.removeExtra(EXTRA_DAY)
        state.screen = Screen.Sort(day)
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun AppRoot(s: AppState) {
    val scope = rememberCoroutineScope()
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { s.refresh(scope) }

    LaunchedEffect(Unit) {
        if (!s.hasAccess) permLauncher.launch(PhotoRepo.requiredPermissions())
    }

    BackHandler(enabled = s.hasAccess && s.screen != Screen.Home) {
        s.screen = if (s.screen is Screen.AlbumDetail) Screen.Albums else Screen.Home
    }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (!s.hasAccess) {
                PermissionScreen { permLauncher.launch(PhotoRepo.requiredPermissions()) }
            } else {
                when (val sc = s.screen) {
                    Screen.Home -> HomeScreen(s)
                    is Screen.Sort -> SortScreen(s, sc.day)
                    Screen.Trash -> TrashScreen(s)
                    Screen.Albums -> AlbumsScreen(s)
                    is Screen.AlbumDetail -> AlbumDetailScreen(s, sc.name)
                }
            }
        }
    }
}

@Composable
fun PermissionScreen(onRequest: () -> Unit) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("📷", style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(16.dp))
        Text(
            "추억을 정리하려면\n추억 접근 권한이 필요해요",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "'모두 허용'을 고르면 모든 추억을 정리할 수 있어요.\n알림 권한도 허용하면 매일 정리할 날짜를 알려드려요.",
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("권한 허용하기") }
        TextButton(onClick = {
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", ctx.packageName, null))
            ctx.startActivity(i)
        }) { Text("설정에서 직접 허용하기") }
    }
}
