package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddShoppingCart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Bill
import com.example.data.BillFormatters
import com.example.data.CartItem
import com.example.data.CommonPackUnits
import com.example.data.Medicine
import com.example.data.PaymentMode
import com.example.data.ShopSettings
import com.example.data.UiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillingScreen(
    medicinesState: UiState<List<Medicine>>,
    cart: CartState,
    shopSettings: ShopSettings,
    lastSavedBill: Bill?,
    onAddMedicine: (Medicine) -> Unit,
    onAddQuickItem: (name: String, packUnit: String, price: Double, qty: Int, expiryDate: String) -> Unit,
    onUpdateQty: (itemKey: String, delta: Int) -> Unit,
    onRemoveItem: (itemKey: String) -> Unit,
    onUpdateCustomer: (String) -> Unit,
    onUpdateDiscount: (Double) -> Unit,
    onUpdatePaymentMode: (PaymentMode) -> Unit,
    onClearCart: () -> Unit,
    onSaveBill: () -> Unit,
    onDismissSavedBill: () -> Unit,
    onNavigateToMedicines: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var showQuickItemSheet by remember { mutableStateOf(false) }
    var showCheckoutSheet by remember { mutableStateOf(false) }

    val cartByMedId = remember(cart.items) {
        cart.items.filter { it.medicineId != null }.associateBy { it.medicineId }
    }
    val quickItems = remember(cart.items) {
        cart.items.filter { it.medicineId == null }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Search & Quick Item Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.search_medicines)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("billing_search_input")
                )

                Surface(
                    onClick = { showQuickItemSheet = true },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("quick_item_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Quick",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            when (medicinesState) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is UiState.Error -> {
                    EmptyStatePanel(
                        icon = Icons.Rounded.MedicalServices,
                        title = "Couldn't load medicines",
                        subtitle = medicinesState.message,
                        actionLabel = "Add Quick Item",
                        onAction = { showQuickItemSheet = true }
                    )
                }

                is UiState.Success -> {
                    val allMeds = medicinesState.data
                    val filtered = remember(allMeds, searchQuery) {
                        val q = searchQuery.trim().lowercase()
                        if (q.isEmpty()) allMeds
                        else allMeds.filter {
                            it.name.lowercase().contains(q) ||
                                it.packUnit.lowercase().contains(q) ||
                                it.hsnCode.lowercase().contains(q) ||
                                it.mfg.lowercase().contains(q)
                        }
                    }

                    if (allMeds.isEmpty() && quickItems.isEmpty()) {
                        EmptyStatePanel(
                            icon = Icons.Rounded.AddShoppingCart,
                            title = "Ready to make a bill",
                            subtitle = "Tap Quick to bill any medicine right now, or save medicines with prices for one-tap billing.",
                            actionLabel = "Add Quick Item",
                            onAction = { showQuickItemSheet = true },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onNavigateToMedicines,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 24.dp)
                                .height(48.dp)
                        ) {
                            Text("Go to Medicines Catalog")
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 4.dp,
                                bottom = if (cart.items.isNotEmpty()) 112.dp else 24.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Show ad-hoc quick items currently in bill at top
                            if (quickItems.isNotEmpty()) {
                                item(key = "quick_header") {
                                    Text(
                                        text = "Quick items in this bill",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                    )
                                }
                                items(quickItems, key = { it.key }) { item ->
                                    QuickCartItemCard(
                                        item = item,
                                        onDecrease = { onUpdateQty(item.key, -1) },
                                        onIncrease = { onUpdateQty(item.key, 1) }
                                    )
                                }
                                if (filtered.isNotEmpty()) {
                                    item(key = "catalog_header") {
                                        Text(
                                            text = "Saved medicines",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                                        )
                                    }
                                }
                            }

                            if (filtered.isEmpty() && searchQuery.isNotBlank()) {
                                item(key = "no_match") {
                                    EmptyStatePanel(
                                        icon = Icons.Rounded.Search,
                                        title = "No medicine found",
                                        subtitle = "Add \"$searchQuery\" directly to this bill.",
                                        actionLabel = "Add Quick Item",
                                        onAction = { showQuickItemSheet = true }
                                    )
                                }
                            } else {
                                items(filtered, key = { it.id }) { medicine ->
                                    val cartItem = cartByMedId[medicine.id]
                                    BillingMedicineCard(
                                        medicine = medicine,
                                        qtyInCart = cartItem?.quantity ?: 0,
                                        onAdd = { onAddMedicine(medicine) },
                                        onDecrease = {
                                            cartItem?.let { onUpdateQty(it.key, -1) }
                                        },
                                        onIncrease = {
                                            cartItem?.let { onUpdateQty(it.key, 1) }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sticky Bottom Checkout Bar
        AnimatedVisibility(
            visible = cart.items.isNotEmpty(),
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Surface(
                onClick = { showCheckoutSheet = true },
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("view_bill_bar")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ShoppingBag,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "${cart.totalUnits}",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = BillFormatters.formatInr(cart.grandTotal),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = if (cart.discountPercent > 0)
                                    "${BillFormatters.formatPlainPrice(cart.discountPercent)}% discount applied"
                                else "${cart.items.size} item(s) • Tap to review",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Checkout",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.ReceiptLong,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (showQuickItemSheet) {
        QuickItemBottomSheet(
            initialName = searchQuery.trim(),
            onAdd = { name, pack, price, qty, expiryDate ->
                onAddQuickItem(name, pack, price, qty, expiryDate)
                searchQuery = ""
                showQuickItemSheet = false
            },
            onDismiss = { showQuickItemSheet = false }
        )
    }

    if (showCheckoutSheet) {
        CheckoutBottomSheet(
            cart = cart,
            onUpdateQty = onUpdateQty,
            onRemoveItem = onRemoveItem,
            onUpdateCustomer = onUpdateCustomer,
            onUpdateDiscount = onUpdateDiscount,
            onUpdatePaymentMode = onUpdatePaymentMode,
            onClearCart = {
                onClearCart()
                showCheckoutSheet = false
            },
            onSaveBill = {
                onSaveBill()
                showCheckoutSheet = false
            },
            onDismiss = { showCheckoutSheet = false }
        )
    }

    lastSavedBill?.let { savedBill ->
        BillSavedBottomSheet(
            bill = savedBill,
            shopSettings = shopSettings,
            onShareText = { shareBillReceipt(context, savedBill, shopSettings) },
            onSharePdf = { shareBillPdf(context, savedBill, shopSettings) },
            onNewBill = onDismissSavedBill
        )
    }
}

@Composable
private fun BillingMedicineCard(
    medicine: Medicine,
    qtyInCart: Int,
    onAdd: () -> Unit,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    val isSelected = qtyInCart > 0
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onAdd() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = medicine.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = medicine.packUnit,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (medicine.stockQty > 0L) {
                        Surface(
                            color = if (medicine.stockQty <= 5L) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Stock: ${medicine.stockQty}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (medicine.stockQty <= 5L) MaterialTheme.colorScheme.onTertiaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (medicine.expiryDate.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Exp: ${medicine.expiryDate}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = BillFormatters.formatInr(medicine.price),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.width(10.dp))

            if (isSelected) {
                QuantityStepper(
                    quantity = qtyInCart,
                    onDecrease = onDecrease,
                    onIncrease = onIncrease
                )
            } else {
                Surface(
                    onClick = onAdd,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add ${medicine.name}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "ADD",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCartItemCard(
    item: CartItem,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.medicineName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val expSuffix = if (item.expiryDate.isNotBlank()) " • Exp: ${item.expiryDate}" else ""
                Text(
                    text = "${item.packUnit} • ${BillFormatters.formatInr(item.unitPrice)} each$expSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            QuantityStepper(
                quantity = item.quantity,
                onDecrease = onDecrease,
                onIncrease = onIncrease
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickItemBottomSheet(
    initialName: String,
    onAdd: (name: String, packUnit: String, price: Double, qty: Int, expiryDate: String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(initialName) }
    var packUnit by remember { mutableStateOf("Strip of 10") }
    var priceText by remember { mutableStateOf("") }
    var expiryDate by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf(1) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Add quick item to bill",
                style = MaterialTheme.typography.headlineSmall
            )
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 80) name = it; error = null },
                label = { Text("Medicine name *") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_name_input")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it.filter { ch -> ch.isDigit() || ch == '.' }; error = null },
                    label = { Text("Price (₹) *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_price_input")
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Qty", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(4.dp))
                    QuantityStepper(
                        quantity = qty,
                        onDecrease = { if (qty > 1) qty-- },
                        onIncrease = { if (qty < 999) qty++ }
                    )
                }
            }
            Text(
                text = "Pack / Unit",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CommonPackUnits.take(6).forEach { unit ->
                    FilterChip(
                        selected = packUnit == unit,
                        onClick = { packUnit = unit },
                        label = { Text(unit) }
                    )
                }
            }
            OutlinedTextField(
                value = expiryDate,
                onValueChange = { if (it.length <= 20) expiryDate = it },
                label = { Text("Expiry / EXP (optional)") },
                placeholder = { Text("e.g. 08/2027") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            error?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    val price = priceText.toDoubleOrNull()
                    when {
                        name.isBlank() -> error = "Please enter medicine name."
                        price == null || price < 0.0 -> error = "Please enter a valid price."
                        else -> onAdd(name, packUnit, price, qty, expiryDate)
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("quick_add_confirm_button")
            ) {
                Text("Add to Bill", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CheckoutBottomSheet(
    cart: CartState,
    onUpdateQty: (itemKey: String, delta: Int) -> Unit,
    onRemoveItem: (itemKey: String) -> Unit,
    onUpdateCustomer: (String) -> Unit,
    onUpdateDiscount: (Double) -> Unit,
    onUpdatePaymentMode: (PaymentMode) -> Unit,
    onClearCart: () -> Unit,
    onSaveBill: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val discountPresets = listOf(0.0, 5.0, 10.0, 15.0, 20.0)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Bill Summary", style = MaterialTheme.typography.headlineSmall)
                TextButton(
                    onClick = onClearCart,
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_clear_cart),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            }

            Spacer(Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cart.items.forEach { item ->
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.medicineName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val expNote = if (item.expiryDate.isNotBlank()) " • Exp: ${item.expiryDate}" else ""
                                Text(
                                    text = "${BillFormatters.formatInr(item.unitPrice)} × ${item.quantity} = ${BillFormatters.formatInr(item.lineTotal)}$expNote",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            QuantityStepper(
                                quantity = item.quantity,
                                onDecrease = { onUpdateQty(item.key, -1) },
                                onIncrease = { onUpdateQty(item.key, 1) }
                            )
                            IconButton(onClick = { onRemoveItem(item.key) }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_delete),
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = cart.customerName,
                onValueChange = onUpdateCustomer,
                label = { Text("Customer name (optional)") },
                placeholder = { Text(stringResource(R.string.walk_in_customer)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("customer_name_input")
            )

            Spacer(Modifier.height(14.dp))
            Text(
                text = "Discount",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                discountPresets.forEach { preset ->
                    FilterChip(
                        selected = cart.discountPercent == preset,
                        onClick = { onUpdateDiscount(preset) },
                        label = { Text(if (preset == 0.0) "None" else "${preset.toInt()}%") }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "Payment mode",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaymentMode.entries.forEach { mode ->
                    FilterChip(
                        selected = cart.paymentMode == mode,
                        onClick = { onUpdatePaymentMode(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Subtotal", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(BillFormatters.formatInr(cart.subtotal), style = MaterialTheme.typography.bodyMedium)
            }
            if (cart.discountPercent > 0.0) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Discount (${BillFormatters.formatPlainPrice(cart.discountPercent)}%)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        "-${BillFormatters.formatInr(cart.discountAmount)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Total Payable", style = MaterialTheme.typography.titleLarge)
                Text(
                    BillFormatters.formatInr(cart.grandTotal),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(18.dp))

            Button(
                onClick = onSaveBill,
                enabled = !cart.isSaving && cart.items.isNotEmpty(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("save_bill_button")
            ) {
                if (cart.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        text = "${stringResource(R.string.save_bill)} • ${BillFormatters.formatInr(cart.grandTotal)}",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BillSavedBottomSheet(
    bill: Bill,
    shopSettings: ShopSettings,
    onShareText: () -> Unit,
    onSharePdf: suspend () -> Unit,
    onNewBill: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var showThermalPrint by remember(bill.id) { mutableStateOf(false) }
    var isSharingPdf by remember(bill.id) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onNewBill,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Bill Saved!",
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = "${bill.billNumber} • ${BillFormatters.formatInr(bill.grandTotal)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            ReceiptSummaryCard(bill = bill, shop = shopSettings)
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { showThermalPrint = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("print_saved_bill_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Print,
                        contentDescription = stringResource(R.string.cd_print),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.print_bill))
                }
                FilledTonalButton(
                    onClick = {
                        if (!isSharingPdf) {
                            scope.launch {
                                isSharingPdf = true
                                try {
                                    onSharePdf()
                                } finally {
                                    isSharingPdf = false
                                }
                            }
                        }
                    },
                    enabled = !isSharingPdf,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("share_pdf_saved_bill_button")
                ) {
                    if (isSharingPdf) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = stringResource(R.string.cd_share_pdf),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.share_pdf))
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onShareText,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("share_saved_bill_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.share_text))
                }
                Button(
                    onClick = onNewBill,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("new_bill_button")
                ) {
                    Text(stringResource(R.string.new_bill))
                }
            }
        }
    }

    if (showThermalPrint) {
        ThermalPrintSheet(
            bill = bill,
            shopSettings = shopSettings,
            onDismiss = { showThermalPrint = false }
        )
    }
}
