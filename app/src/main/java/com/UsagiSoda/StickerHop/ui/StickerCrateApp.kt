package com.UsagiSoda.StickerHop.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigationevent.NavigationEvent
import com.UsagiSoda.StickerHop.ui.components.HowImportWorksDialog
import com.UsagiSoda.StickerHop.ui.components.StickerCrateBottomBar
import com.UsagiSoda.StickerHop.ui.components.StickerCrateTab
import com.UsagiSoda.StickerHop.ui.model.StickerPack
import com.UsagiSoda.StickerHop.ui.screens.ImportPackScreen
import com.UsagiSoda.StickerHop.ui.screens.MyStickerPacksScreen
import com.UsagiSoda.StickerHop.ui.screens.PackDetailsScreen
import com.UsagiSoda.StickerHop.whatsapp.WhatsAppHelper
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private object StickerCrateRoutes {
    const val IMPORT = "import"
    const val MY_PACKS = "my_packs"
    const val PACK_DETAILS = "pack_details/{packId}"

    fun packDetails(packId: String): String = "pack_details/$packId"

    fun isTopLevel(route: String?): Boolean = route == IMPORT || route == MY_PACKS
}

// Curvas de movimiento Material 3 / Predictive Back de Android 15-17
private val PredictiveBackEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)
private val EmphasizedDecelerateEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val EmphasizedAccelerateEasing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

@Composable
fun StickerCrateApp(
    viewModel: StickerCrateViewModel = viewModel()
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val uiState by viewModel.uiState.collectAsState()
    var showHelpDialog by remember { mutableStateOf(false) }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val selectedTab = when (currentRoute) {
        StickerCrateRoutes.IMPORT -> StickerCrateTab.IMPORT
        else -> StickerCrateTab.MY_PACKS
    }

    fun showMessage(message: String) {
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    val whatsAppLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val wasAdded = result.resultCode == Activity.RESULT_OK
        val validationError = WhatsAppHelper.extractValidationError(result.data)
        viewModel.onWhatsAppAddResult(wasAdded = wasAdded, validationError = validationError)
    }

    // Refresh WhatsApp whitelist status whenever the app resumes
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSavedPacks()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Handle one-shot events (snackbars & WhatsApp intents)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is StickerCrateEvent.ShowMessage -> showMessage(event.message)
                is StickerCrateEvent.LaunchWhatsAppAddPack -> {
                    val intent = WhatsAppHelper.createAddPackIntent(
                        identifier = event.identifier,
                        packName = event.packName
                    )
                    try {
                        whatsAppLauncher.launch(intent)
                    } catch (_: ActivityNotFoundException) {
                        showMessage("WhatsApp is not installed or doesn't support sticker packs.")
                    }
                }
            }
        }
    }

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        showMessage("Copied $text")
    }

    fun sharePackLink(pack: StickerPack) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, pack.title)
            putExtra(Intent.EXTRA_TEXT, "Check out the ${pack.title} sticker pack: ${pack.telegramUrl}")
        }
        context.startActivity(Intent.createChooser(intent, "Share ${pack.title}"))
    }

    fun navigateToTab(tab: StickerCrateTab) {
        val targetRoute = when (tab) {
            StickerCrateTab.IMPORT -> StickerCrateRoutes.IMPORT
            StickerCrateTab.MY_PACKS -> StickerCrateRoutes.MY_PACKS
        }
        navController.navigate(targetRoute) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            StickerCrateBottomBar(
                selectedTab = selectedTab,
                onTabSelected = ::navigateToTab
            )
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = StickerCrateRoutes.IMPORT,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding()),
            enterTransition = {
                if (
                    StickerCrateRoutes.isTopLevel(initialState.destination.route) &&
                    StickerCrateRoutes.isTopLevel(targetState.destination.route)
                ) {
                    fadeIn(
                        animationSpec = tween(
                            durationMillis = 220,
                            delayMillis = 50,
                            easing = EmphasizedDecelerateEasing
                        )
                    ) + scaleIn(
                        initialScale = 0.98f,
                        animationSpec = tween(
                            durationMillis = 220,
                            delayMillis = 50,
                            easing = EmphasizedDecelerateEasing
                        )
                    )
                } else {
                    slideInHorizontally(
                        animationSpec = tween(320, easing = EmphasizedDecelerateEasing)
                    ) { fullWidth -> (fullWidth * 0.12f).roundToInt() } +
                        fadeIn(
                            animationSpec = tween(220, easing = EmphasizedDecelerateEasing)
                        )
                }
            },
            exitTransition = {
                if (
                    StickerCrateRoutes.isTopLevel(initialState.destination.route) &&
                    StickerCrateRoutes.isTopLevel(targetState.destination.route)
                ) {
                    fadeOut(
                        animationSpec = tween(100, easing = EmphasizedAccelerateEasing)
                    )
                } else {
                    slideOutHorizontally(
                        animationSpec = tween(320, easing = EmphasizedDecelerateEasing)
                    ) { fullWidth -> -(fullWidth * 0.06f).roundToInt() } +
                        fadeOut(
                            animationSpec = tween(180, easing = EmphasizedAccelerateEasing),
                            targetAlpha = 0.85f
                        )
                }
            },
            popEnterTransition = {
                slideInHorizontally(
                    animationSpec = tween(300, easing = EmphasizedDecelerateEasing)
                ) { fullWidth -> -(fullWidth * 0.08f).roundToInt() } +
                    fadeIn(
                        animationSpec = tween(240, easing = EmphasizedDecelerateEasing)
                    )
            },
            popExitTransition = {
                slideOutHorizontally(
                    animationSpec = tween(260, easing = EmphasizedAccelerateEasing)
                ) { fullWidth -> (fullWidth * 0.14f).roundToInt() } +
                    fadeOut(
                        animationSpec = tween(200, easing = EmphasizedAccelerateEasing)
                    )
            },
            // Transición de gesto de volver predictivo (Android 16-17):
            // la pantalla saliente se despega del borde deslizado, escala suavemente al 90%
            // y se desvanece mientras la pantalla anterior entra en paralelo desde el mismo borde.
            predictivePopEnterTransition = { swipeEdge ->
                val isFromLeft = swipeEdge != NavigationEvent.EDGE_RIGHT
                slideInHorizontally(
                    animationSpec = tween(300, easing = PredictiveBackEasing)
                ) { fullWidth ->
                    if (isFromLeft) -(fullWidth * 0.06f).roundToInt()
                    else (fullWidth * 0.06f).roundToInt()
                } + fadeIn(
                    animationSpec = tween(300, easing = PredictiveBackEasing),
                    initialAlpha = 0.75f
                )
            },
            predictivePopExitTransition = { swipeEdge ->
                val isFromLeft = swipeEdge != NavigationEvent.EDGE_RIGHT
                scaleOut(
                    targetScale = 0.90f,
                    transformOrigin = TransformOrigin(
                        pivotFractionX = if (isFromLeft) 0.85f else 0.15f,
                        pivotFractionY = 0.5f
                    ),
                    animationSpec = tween(300, easing = PredictiveBackEasing)
                ) + slideOutHorizontally(
                    animationSpec = tween(300, easing = PredictiveBackEasing)
                ) { fullWidth ->
                    if (isFromLeft) (fullWidth * 0.10f).roundToInt()
                    else -(fullWidth * 0.10f).roundToInt()
                } + fadeOut(
                    animationSpec = tween(
                        durationMillis = 220,
                        delayMillis = 80,
                        easing = EmphasizedAccelerateEasing
                    )
                )
            }
        ) {
            composable(StickerCrateRoutes.IMPORT) {
                ImportPackScreen(
                    urlInput = uiState.urlInput,
                    isLinkValid = uiState.isLinkValid,
                    isLoadingPreview = uiState.isLoadingPreview,
                    previewError = uiState.previewError,
                    previewPack = uiState.previewPack,
                    expectedPartsCount = uiState.expectedPartsCount,
                    importProgress = uiState.importProgress,
                    isConvertedSaved = uiState.isConvertedSaved,
                    recentPacks = uiState.packs.take(2),
                    onUrlChange = { viewModel.onUrlInputChange(it, immediate = false) },
                    onPasteClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clipText = clipboard?.primaryClip?.getItemAt(0)
                            ?.coerceToText(context)?.toString()?.trim()
                        if (!clipText.isNullOrBlank()) {
                            viewModel.onUrlInputChange(clipText, immediate = true)
                        } else {
                            showMessage("Clipboard is empty. Copy a t.me/addstickers link first.")
                        }
                    },
                    onRetryPreview = viewModel::retryPreview,
                    onConvertAndSave = { viewModel.convertAndSaveCurrentPack(alsoAddToWhatsApp = false) },
                    onAddDirectlyToWhatsApp = { viewModel.convertAndSaveCurrentPack(alsoAddToWhatsApp = true) },
                    onSeeAllClick = { navigateToTab(StickerCrateTab.MY_PACKS) },
                    onPackClick = { packId ->
                        navController.navigate(StickerCrateRoutes.packDetails(packId))
                    },
                    onHelpClick = { showHelpDialog = true }
                )
            }

            composable(StickerCrateRoutes.MY_PACKS) {
                MyStickerPacksScreen(
                    packs = uiState.packs,
                    searchQuery = uiState.searchQuery,
                    activeFilter = uiState.activeFilter,
                    updatingPackIds = uiState.updatingPackIds,
                    onSearchQueryChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onPackClick = { packId ->
                        navController.navigate(StickerCrateRoutes.packDetails(packId))
                    },
                    onAddToWhatsApp = viewModel::requestAddPackToWhatsApp,
                    onUpdatePack = viewModel::updatePackFromTelegram,
                    onCopyPackLink = { pack ->
                        copyToClipboard("Telegram sticker pack", pack.telegramUrl)
                    },
                    onDeletePack = viewModel::deletePack,
                    onImportNewClick = { navigateToTab(StickerCrateTab.IMPORT) },
                    onHelpClick = { showHelpDialog = true }
                )
            }

            composable(
                route = StickerCrateRoutes.PACK_DETAILS,
                arguments = listOf(navArgument("packId") { type = NavType.StringType })
            ) { entry ->
                val packId = entry.arguments?.getString("packId")
                val pack = uiState.packs.find { it.id == packId }

                if (pack != null) {
                    PackDetailsScreen(
                        pack = pack,
                        isUpdating = pack.id in uiState.updatingPackIds,
                        updatesChecked = pack.id in uiState.updatedPackIds,
                        onBackClick = { navController.popBackStack() },
                        onShareClick = { sharePackLink(pack) },
                        onCopySourceLink = { copyToClipboard("Telegram sticker pack", pack.telegramUrl) },
                        onAddPackToWhatsApp = { viewModel.requestAddPackToWhatsApp(pack.id) },
                        onAddPartToWhatsApp = { partId ->
                            viewModel.requestAddPartToWhatsApp(pack.id, partId)
                        },
                        onCheckUpdates = { viewModel.updatePackFromTelegram(pack.id) }
                    )
                } else {
                    LaunchedEffect(packId) {
                        navController.popBackStack()
                    }
                }
            }
        }
    }

    if (showHelpDialog) {
        HowImportWorksDialog(onDismiss = { showHelpDialog = false })
    }
}
