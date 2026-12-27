package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Bill
import com.example.data.BillFormatters
import com.example.data.PaymentMode
import com.example.data.ShopSettings
import com.example.data.UiState
import kotlinx.coroutines.launch

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    TODAY("Today"),
    CASH("Cash"),
    UPI("UPI"),
    CARD("Card")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    billsState: UiState<List<Bill>>,
    shopSettings: ShopSettings,
    onUpdatePaymentMode: (billId: String, mode: PaymentMode) -> Unit,
    onDeleteBill: (billId: String) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var selectedBillId by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Bill?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        when (billsState) {
            is UiState.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            is UiState.Error -> {
                EmptyStatePanel(
                    icon = Icons.Rounded.History,
                    title = "Couldn't load bills",
                    subtitle = billsState.message
                )
            }

            is UiState.Success -> {
                val allBills = billsState.data
                val todayBills = remember(allBills) { allBills.filter { BillFormatters.isToday(it.createdAt) } }
                val todayTotal = remember(todayBills) { todayBills.sumOf { it.grandTotal } }
                val totalRevenue = remember(allBills) { allBills.sumOf { it.grandTotal } }

                val selectedBill = remember(allBills, selectedBillId) {
                    allBills.firstOrNull { it.id == selectedBillId }
                }

                val filtered = remember(allBills, searchQuery, activeFilter) {
                    val q = searchQuery.trim().lowercase()
                    allBills.filter { bill ->
                        val matchQuery = q.isEmpty() ||
                            bill.billNumber.lowercase().contains(q) ||
                            bill.customerName.lowercase().contains(q)
                        val matchFilter = when (activeFilter) {
                            HistoryFilter.ALL -> true
                            HistoryFilter.TODAY -> BillFormatters.isToday(bill.createdAt)
                            HistoryFilter.CASH -> bill.paymentMode == PaymentMode.CASH.name
                            HistoryFilter.UPI -> bill.paymentMode == PaymentMode.UPI.name
                            HistoryFilter.CARD -> bill.paymentMode == PaymentMode.CARD.name
                        }
                        matchQuery && matchFilter
                    }
                }

                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Today's Sales Hero Card
                    item(key = "summary_card") {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                            )
                                        )
                                    )
                                    .padding(20.dp)
                            ) {
                                Column {
                                    Text(
                                        text = "Today's Sales",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = BillFormatters.formatInr(todayTotal),
                                        style = MaterialTheme.typography.displaySmall,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        SummaryStatPill(
                                            label = "Today",
                                            value = "${todayBills.size} bills",
                                            modifier = Modifier.weight(1f)
                                        )
                                        SummaryStatPill(
                                            label = "All time",
                                            value = BillFormatters.formatInr(totalRevenue),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (allBills.isNotEmpty()) {
                        item(key = "search_bar") {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text(stringResource(R.string.search_bills)) },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_clear_search))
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
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                            )
                        }

                        item(key = "filter_chips") {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HistoryFilter.entries.forEach { filter ->
                                    FilterChip(
                                        selected = activeFilter == filter,
                                        onClick = { activeFilter = filter },
                                        label = { Text(filter.label) }
                                    )
                                }
                            }
                        }
                    }

                    if (allBills.isEmpty()) {
                        item(key = "empty_all") {
                            EmptyStatePanel(
                                icon = Icons.Rounded.ReceiptLong,
                                title = "No bills saved yet",
                                subtitle = "Create your first bill on the Bill tab. Every saved receipt appears here."
                            )
                        }
                    } else if (filtered.isEmpty()) {
                        item(key = "empty_filtered") {
                            EmptyStatePanel(
                                icon = Icons.Rounded.Search,
                                title = "No matching bills",
                                subtitle = "Try clearing your search or selecting All."
                            )
                        }
                    } else {
                        items(filtered, key = { it.id }) { bill ->
                            HistoryBillCard(
                                bill = bill,
                                onClick = { selectedBillId = bill.id }
                            )
                        }
                        item(key = "bottom_spacer") {
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                var billToPrint by remember { mutableStateOf<Bill?>(null) }

                selectedBill?.let { bill ->
                    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    val scope = rememberCoroutineScope()
                    var isSharingPdf by remember(bill.id) { mutableStateOf(false) }

                    ModalBottomSheet(
                        onDismissRequest = { selectedBillId = null },
                        sheetState = sheetState,
                        containerColor = MaterialTheme.colorScheme.background
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp)
                                .padding(bottom = 28.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Receipt", style = MaterialTheme.typography.headlineSmall)
                                IconButton(onClick = { pendingDelete = bill }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.cd_delete),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            ReceiptSummaryCard(bill = bill, shop = shopSettings)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "Payment mode",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PaymentMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = bill.paymentMode == mode.name,
                                        onClick = {
                                            if (bill.paymentMode != mode.name) {
                                                onUpdatePaymentMode(bill.id, mode)
                                            }
                                        },
                                        label = { Text(mode.label) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { billToPrint = bill },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("history_print_bill_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Print,
                                        contentDescription = stringResource(R.string.cd_print),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.print_bill))
                                }
                                Button(
                                    onClick = {
                                        if (!isSharingPdf) {
                                            scope.launch {
                                                isSharingPdf = true
                                                try {
                                                    shareBillPdf(context, bill, shopSettings)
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
                                        .testTag("history_share_pdf_button")
                                ) {
                                    if (isSharingPdf) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = MaterialTheme.colorScheme.onPrimary,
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
                                    onClick = { shareBillReceipt(context, bill, shopSettings) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("history_share_bill_button")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.share_text))
                                }
                                OutlinedButton(
                                    onClick = { selectedBillId = null },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                ) {
                                    Text("Close")
                                }
                            }
                        }
                    }
                }

                billToPrint?.let { bill ->
                    ThermalPrintSheet(
                        bill = bill,
                        shopSettings = shopSettings,
                        onDismiss = { billToPrint = null }
                    )
                }
            }
        }
    }

    pendingDelete?.let { bill ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete bill?") },
            text = { Text("Permanently remove ${bill.billNumber} (${BillFormatters.formatInr(bill.grandTotal)})?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteBill(bill.id)
                        if (selectedBillId == bill.id) selectedBillId = null
                        pendingDelete = null
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDelete = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SummaryStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HistoryBillCard(
    bill: Bill,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("bill_history_card")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bill.customerName.ifBlank { stringResource(R.string.walk_in_customer) },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${bill.billNumber} • ${BillFormatters.formatShortTime(bill.createdAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = bill.paymentModeEnum.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "${bill.itemCount} unit(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = BillFormatters.formatInr(bill.grandTotal),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
