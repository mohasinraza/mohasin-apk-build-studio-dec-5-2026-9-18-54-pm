package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.AiRepairScreen
import com.example.ui.screens.ApkToolsScreen
import com.example.ui.screens.BuildApkScreen
import com.example.ui.screens.BuildHistoryScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.LivePreviewScreen
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.state.StudioViewModel
import com.example.ui.theme.MohasinStudioTheme
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioTextPrimary

private object Routes {
    const val OVERVIEW = "overview"
    const val LIVE = "live"
    const val FILES = "files"
    const val BUILD_APK = "build_apk"
    const val SETTINGS = "settings"
    const val BUILD_HISTORY = "build_history"
    const val APK_TOOLS = "apk_tools"
    const val DIAGNOSTICS = "diagnostics"
    const val AI_REPAIR = "ai_repair"
}

private data class BottomTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val bottomTabs = listOf(
    BottomTab(Routes.OVERVIEW, "Overview", Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "nav_overview"),
    BottomTab(Routes.LIVE, "Live", Icons.Filled.PhoneAndroid, Icons.Outlined.PhoneAndroid, "nav_live"),
    BottomTab(Routes.FILES, "Files", Icons.Filled.Folder, Icons.Outlined.Folder, "nav_files"),
    BottomTab(Routes.BUILD_APK, "Build APK", Icons.Filled.Build, Icons.Outlined.Build, "nav_build_apk")
)

class MainActivity : ComponentActivity() {
    private val viewModel: StudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MohasinStudioTheme {
                MohasinStudioApp(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MohasinStudioApp(viewModel: StudioViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val allProjects by viewModel.allProjects.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val readinessChecks by viewModel.readinessChecks.collectAsStateWithLifecycle()
    val buildHistory by viewModel.buildHistory.collectAsStateWithLifecycle()
    val repairHistory by viewModel.repairHistory.collectAsStateWithLifecycle()
    val buildSession by viewModel.buildSession.collectAsStateWithLifecycle()
    val selectedBuildType by viewModel.selectedBuildType.collectAsStateWithLifecycle()
    val selectedJdk by viewModel.selectedJdk.collectAsStateWithLifecycle()
    val fileBrowserState by viewModel.fileBrowserState.collectAsStateWithLifecycle()
    val livePreview by viewModel.livePreview.collectAsStateWithLifecycle()
    val apkInspection by viewModel.apkInspection.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()
    val isVerifyingGithub by viewModel.isVerifyingGithub.collectAsStateWithLifecycle()

    var pendingKeystoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingKeystoreName by remember { mutableStateOf<String?>(null) }

    val importProjectLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importProjectUri(it) }
    }

    val importKeystoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingKeystoreUri = uri
            pendingKeystoreName = viewModel.resolveUriFileName(uri)
            viewModel.postBanner("Selected ${pendingKeystoreName}. Enter alias & passwords to save.")
        }
    }

    val launchProjectImport = {
        importProjectLauncher.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/vnd.android.package-archive",
                "text/html",
                "application/octet-stream"
            )
        )
    }

    val launchKeystorePicker = {
        importKeystoreLauncher.launch(arrayOf("*/*"))
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.OVERVIEW
    val isTopTab = bottomTabs.any { it.route == currentRoute }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val screenTitle = when (currentRoute) {
        Routes.OVERVIEW -> "Mohasin APK Build Studio"
        Routes.LIVE -> "Live Preview"
        Routes.FILES -> "Project File Manager"
        Routes.BUILD_APK -> "Cloud Build Studio"
        Routes.SETTINGS -> "Studio Settings"
        Routes.BUILD_HISTORY -> "Build History"
        Routes.APK_TOOLS -> "APK Tools"
        Routes.DIAGNOSTICS -> "Build Diagnostics"
        Routes.AI_REPAIR -> "AI Repair Engine"
        else -> "Mohasin APK Build Studio"
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            containerColor = StudioObsidian,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = StudioSurface,
                        titleContentColor = StudioTextPrimary
                    ),
                    navigationIcon = {
                        if (!isTopTab) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Navigate back"
                                )
                            }
                        }
                    },
                    title = {
                        Text(
                            text = screenTitle,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        if (currentRoute != Routes.SETTINGS) {
                            IconButton(
                                onClick = { navController.navigate(Routes.SETTINGS) },
                                modifier = Modifier.testTag("open_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = "Open Settings",
                                    tint = StudioCyan
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail && isTopTab) {
                    NavigationBar(containerColor = StudioSurface) {
                        bottomTabs.forEach { tab ->
                            val selected = backStackEntry?.destination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = StudioSurface) {
                        bottomTabs.forEach { tab ->
                            val selected = backStackEntry?.destination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.OVERVIEW
                    ) {
                        composable(Routes.OVERVIEW) {
                            OverviewScreen(
                                activeProject = activeProject,
                                allProjects = allProjects,
                                preferences = preferences,
                                readinessChecks = readinessChecks,
                                buildHistory = buildHistory,
                                buildSession = buildSession,
                                isImporting = isImporting,
                                parseStringList = viewModel::parseStringList,
                                onImportClick = launchProjectImport,
                                onSelectProject = viewModel::selectProject,
                                onDeleteProject = viewModel::deleteProject,
                                onOpenApkTools = { navController.navigate(Routes.APK_TOOLS) },
                                onOpenCloudBuild = { navigateToTab(Routes.BUILD_APK) },
                                onOpenAiEngine = { navController.navigate(Routes.AI_REPAIR) },
                                onOpenLivePreview = { navigateToTab(Routes.LIVE) },
                                onOpenBuildHistory = { navController.navigate(Routes.BUILD_HISTORY) },
                                onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                            )
                        }

                        composable(Routes.LIVE) {
                            val latestApk = viewModel.findLatestApkFile(activeProject)
                            LivePreviewScreen(
                                livePreview = livePreview,
                                preferences = preferences,
                                availableApk = latestApk,
                                onUploadLatestApk = { viewModel.uploadApkToAppetize(latestApk) },
                                onPickApkToImport = launchProjectImport,
                                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                            )
                        }

                        composable(Routes.FILES) {
                            FilesScreen(
                                activeProject = activeProject,
                                state = fileBrowserState,
                                onImportClick = launchProjectImport,
                                onOpenDir = viewModel::openDirectory,
                                onNavigateUp = viewModel::navigateUpDirectory,
                                onOpenFile = viewModel::openFile,
                                onCloseFile = viewModel::closeOpenFile,
                                onUpdateFileContent = viewModel::updateOpenFileContent,
                                onSaveFile = viewModel::saveOpenFile,
                                onCreateEntry = viewModel::createNewFileOrFolder,
                                onDeleteEntry = viewModel::deleteFileEntry,
                                onRestoreFile = viewModel::restoreFileFromBackup,
                                onRestoreWholeProject = viewModel::restoreWholeProjectBackup,
                                onSearchChange = viewModel::updateSearch,
                                onExportProjectZip = {
                                    viewModel.exportActiveProjectZip { zipFile ->
                                        context.startActivity(
                                            android.content.Intent.createChooser(
                                                viewModel.buildShareFileIntent(zipFile),
                                                "Export Project Archive"
                                            )
                                        )
                                    }
                                }
                            )
                        }

                        composable(Routes.BUILD_APK) {
                            BuildApkScreen(
                                activeProject = activeProject,
                                selectedBuildType = selectedBuildType,
                                selectedJdk = selectedJdk,
                                pendingKeystoreName = pendingKeystoreName,
                                preferences = preferences,
                                readinessChecks = readinessChecks,
                                buildSession = buildSession,
                                onSelectBuildType = viewModel::setBuildType,
                                onSelectJdk = viewModel::setSelectedJdk,
                                onAutoFixCheck = viewModel::autoFixReadinessCheck,
                                onAutoFixAll = viewModel::autoFixAllReadinessChecks,
                                onStartBuild = viewModel::startCloudBuild,
                                onStopBuild = viewModel::stopRepair,
                                onManualRepair = viewModel::triggerManualRepair,
                                onToggleAutoRepair = { engine, auto, max ->
                                    viewModel.saveStudioSettings(
                                        engine,
                                        auto,
                                        max,
                                        preferences.defaultBuildType,
                                        preferences.privateReposByDefault
                                    )
                                },
                                onPickKeystoreFile = launchKeystorePicker,
                                onSaveSigningConfig = { alias, storePass, keyPass ->
                                    viewModel.importAndSaveSigningConfig(
                                        pendingKeystoreUri,
                                        alias,
                                        storePass,
                                        keyPass
                                    )
                                    pendingKeystoreUri = null
                                    pendingKeystoreName = null
                                },
                                onGenerateKeystore = { alias, storePass, keyPass ->
                                    viewModel.generateReleaseKeystore(alias, storePass, keyPass)
                                    pendingKeystoreUri = null
                                    pendingKeystoreName = null
                                },
                                onGetKeystoreBase64 = viewModel::getKeystoreBase64ForSecrets,
                                onShareArtifact = { file ->
                                    context.startActivity(
                                        android.content.Intent.createChooser(
                                            viewModel.buildShareFileIntent(file),
                                            "Export ${file.name}"
                                        )
                                    )
                                },
                                onLaunchLivePreview = { apkFile ->
                                    viewModel.uploadApkToAppetize(apkFile)
                                    navigateToTab(Routes.LIVE)
                                },
                                onImportClick = launchProjectImport,
                                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                                onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                                onToastMessage = viewModel::postBanner
                            )
                        }

                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                preferences = preferences,
                                isVerifyingGithub = isVerifyingGithub,
                                onVerifyGithubToken = viewModel::verifyAndSaveGithubToken,
                                onDisconnectGithub = viewModel::disconnectGithub,
                                onSaveApiKeys = viewModel::saveApiKeys,
                                onClearKey = viewModel::clearSpecificKey,
                                onSavePreferences = viewModel::saveStudioSettings,
                                onPickKeystore = launchKeystorePicker,
                                onSaveSigning = { alias, storePass, keyPass ->
                                    viewModel.importAndSaveSigningConfig(
                                        pendingKeystoreUri,
                                        alias,
                                        storePass,
                                        keyPass
                                    )
                                    pendingKeystoreUri = null
                                    pendingKeystoreName = null
                                },
                                onGenerateKeystore = { alias, storePass, keyPass ->
                                    viewModel.generateReleaseKeystore(alias, storePass, keyPass)
                                    pendingKeystoreUri = null
                                    pendingKeystoreName = null
                                },
                                onClearSigning = viewModel::clearSigningConfig
                            )
                        }

                        composable(Routes.BUILD_HISTORY) {
                            BuildHistoryScreen(
                                builds = buildHistory,
                                onShareArtifact = { file ->
                                    context.startActivity(
                                        android.content.Intent.createChooser(
                                            viewModel.buildShareFileIntent(file),
                                            "Export ${file.name}"
                                        )
                                    )
                                },
                                onLaunchPreview = { apkFile ->
                                    viewModel.uploadApkToAppetize(apkFile)
                                    navigateToTab(Routes.LIVE)
                                },
                                onManualRepair = { buildId, logs ->
                                    viewModel.triggerManualRepair(buildId, logs)
                                    navController.navigate(Routes.AI_REPAIR)
                                }
                            )
                        }

                        composable(Routes.APK_TOOLS) {
                            ApkToolsScreen(
                                inspection = apkInspection,
                                onImportApkClick = launchProjectImport,
                                onShareApk = { file ->
                                    context.startActivity(
                                        android.content.Intent.createChooser(
                                            viewModel.buildShareFileIntent(file),
                                            "Export ${file.name}"
                                        )
                                    )
                                },
                                onSendToLivePreview = { apkFile ->
                                    viewModel.uploadApkToAppetize(apkFile)
                                    navigateToTab(Routes.LIVE)
                                }
                            )
                        }

                        composable(Routes.DIAGNOSTICS) {
                            DiagnosticsScreen(
                                activeProject = activeProject,
                                checks = readinessChecks,
                                parseStringList = viewModel::parseStringList,
                                onRefreshChecks = { viewModel.refreshReadiness() },
                                onAutoFixCheck = viewModel::autoFixReadinessCheck,
                                onAutoFixAll = viewModel::autoFixAllReadinessChecks,
                                onOpenBuildTab = { navigateToTab(Routes.BUILD_APK) },
                                onImportClick = launchProjectImport
                            )
                        }

                        composable(Routes.AI_REPAIR) {
                            AiRepairScreen(
                                activeProject = activeProject,
                                preferences = preferences,
                                buildSession = buildSession,
                                latestFailedBuild = buildHistory.firstOrNull { it.status == "FAILED" },
                                repairHistory = repairHistory,
                                parseStringList = viewModel::parseStringList,
                                parseDiffList = viewModel::parseDiffList,
                                onSelectAiEngine = { engine, auto, max ->
                                    viewModel.saveStudioSettings(
                                        engine,
                                        auto,
                                        max,
                                        preferences.defaultBuildType,
                                        preferences.privateReposByDefault
                                    )
                                },
                                onTriggerManualRepair = viewModel::triggerManualRepair,
                                onStopRepair = viewModel::stopRepair,
                                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                            )
                        }
                    }
                }
            }
        }
    }
}
