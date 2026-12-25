package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.configureAppCheck
import com.example.auth.signOut
import com.example.data.MedBillRepository
import com.example.data.PdfMedicineExtractor
import com.example.ui.AuthScreen
import com.example.ui.BillingScreen
import com.example.ui.HistoryScreen
import com.example.ui.MedBillViewModel
import com.example.ui.MedicinesScreen
import com.example.ui.ShopSettingsDialog
import com.example.ui.theme.MedBillTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

private enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    BILL(R.string.nav_bill, Icons.Rounded.ReceiptLong, Icons.Outlined.ReceiptLong, "nav_bill"),
    MEDICINES(R.string.nav_medicines, Icons.Rounded.Medication, Icons.Outlined.Medication, "nav_medicines"),
    HISTORY(R.string.nav_history, Icons.Rounded.History, Icons.Outlined.History, "nav_history")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        setContent {
            MedBillTheme {
                MedBillRoot()
            }
        }
    }
}

@Composable
private fun MedBillRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        val uid = user.uid
        key(uid) {
            MedBillHome(
                userId = uid,
                userEmail = user.email
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MedBillHome(
    userId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: MedBillViewModel = viewModel(
        key = userId,
        factory = viewModelFactory {
            initializer {
                val appContext = context.applicationContext
                MedBillViewModel(
                    repository = MedBillRepository(appContext),
                    pdfExtractor = PdfMedicineExtractor(appContext)
                )
            }
        }
    )

    val medicinesState by viewModel.medicinesState.collectAsStateWithLifecycle()
    val billsState by viewModel.billsState.collectAsStateWithLifecycle()
    val shopSettings by viewModel.shopSettingsState.collectAsStateWithLifecycle()
    val cart by viewModel.cart.collectAsStateWithLifecycle()
    val lastSavedBill by viewModel.lastSavedBill.collectAsStateWithLifecycle()
    val pdfImportState by viewModel.pdfImportState.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(AppTab.BILL) }
    var showShopSettings by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Back from secondary tabs returns to Bill tab
    BackHandler(enabled = currentTab != AppTab.BILL) {
        currentTab = AppTab.BILL
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.navigationBars,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.LocalPharmacy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = shopSettings.shopName.ifBlank { stringResource(R.string.app_name) },
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showShopSettings = true },
                            modifier = Modifier.testTag("shop_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Storefront,
                                contentDescription = stringResource(R.string.cd_settings),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    if (tab == AppTab.BILL && cart.totalUnits > 0) {
                                        BadgedBox(
                                            badge = {
                                                Badge { Text(cart.totalUnits.toString()) }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    }
                                },
                                label = { Text(stringResource(tab.labelRes)) },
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
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.weight(0.2f))
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    if (tab == AppTab.BILL && cart.totalUnits > 0) {
                                        BadgedBox(
                                            badge = { Badge { Text(cart.totalUnits.toString()) } }
                                        ) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    }
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)
                    ) {
                        when (currentTab) {
                            AppTab.BILL -> BillingScreen(
                                medicinesState = medicinesState,
                                cart = cart,
                                shopSettings = shopSettings,
                                lastSavedBill = lastSavedBill,
                                onAddMedicine = viewModel::addMedicineToCart,
                                onAddQuickItem = viewModel::addQuickItemToCart,
                                onUpdateQty = viewModel::updateCartItemQty,
                                onRemoveItem = viewModel::removeCartItem,
                                onUpdateCustomer = viewModel::updateCustomerName,
                                onUpdateDiscount = viewModel::updateDiscountPercent,
                                onUpdatePaymentMode = viewModel::updatePaymentMode,
                                onClearCart = viewModel::clearCart,
                                onSaveBill = viewModel::saveCurrentBill,
                                onDismissSavedBill = viewModel::dismissSavedBillSheet,
                                onNavigateToMedicines = { currentTab = AppTab.MEDICINES }
                            )

                            AppTab.MEDICINES -> MedicinesScreen(
                                medicinesState = medicinesState,
                                pdfImportState = pdfImportState,
                                onImportPdf = viewModel::importMedicinesFromPdf,
                                onImportImage = viewModel::importMedicinesFromImage,
                                onDismissPdfImport = viewModel::dismissPdfImportState,
                                onSaveMedicine = viewModel::saveMedicine,
                                onDeleteMedicine = viewModel::deleteMedicine
                            )

                            AppTab.HISTORY -> HistoryScreen(
                                billsState = billsState,
                                shopSettings = shopSettings,
                                onUpdatePaymentMode = viewModel::updateBillPaymentMode,
                                onDeleteBill = viewModel::deleteBill
                            )
                        }
                    }
                }
            }
        }
    }

    if (showShopSettings) {
        ShopSettingsDialog(
            currentSettings = shopSettings,
            userEmail = userEmail,
            onSave = { name, phone, address, licenseNumber ->
                viewModel.saveShopSettings(name, phone, address, licenseNumber) {
                    showShopSettings = false
                }
            },
            onSignOut = {
                signOut(credentialManager = credentialManager, scope = scope)
            },
            onDismiss = { showShopSettings = false }
        )
    }
}
