package com.example.ui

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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BillFormatters
import com.example.data.CommonPackUnits
import com.example.data.Medicine
import com.example.data.UiState

@Composable
fun MedicinesScreen(
    medicinesState: UiState<List<Medicine>>,
    onSaveMedicine: (
        existingId: String?,
        name: String,
        packUnit: String,
        price: Double,
        stockQty: Long,
        onDone: () -> Unit
    ) -> Unit,
    onDeleteMedicine: (medicineId: String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showLowStockOnly by remember { mutableStateOf(false) }
    var editingMedicine by remember { mutableStateOf<Medicine?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Medicine?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.search_medicines)) },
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
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("medicines_search_input")
            )

            when (medicinesState) {
                is UiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                is UiState.Error -> {
                    EmptyStatePanel(
                        icon = Icons.Rounded.Medication,
                        title = "Couldn't load medicines",
                        subtitle = medicinesState.message
                    )
                }

                is UiState.Success -> {
                    val allMeds = medicinesState.data
                    val lowStockCount = remember(allMeds) { allMeds.count { it.stockQty in 1L..5L } }
                    val filtered = remember(allMeds, searchQuery, showLowStockOnly) {
                        val q = searchQuery.trim().lowercase()
                        allMeds.filter { med ->
                            val matchQuery = q.isEmpty() ||
                                med.name.lowercase().contains(q) ||
                                med.packUnit.lowercase().contains(q)
                            val matchStock = !showLowStockOnly || med.stockQty <= 5L
                            matchQuery && matchStock
                        }
                    }

                    if (allMeds.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = !showLowStockOnly,
                                onClick = { showLowStockOnly = false },
                                label = { Text("All (${allMeds.size})") }
                            )
                            FilterChip(
                                selected = showLowStockOnly,
                                onClick = { showLowStockOnly = true },
                                leadingIcon = if (lowStockCount > 0) {
                                    {
                                        Icon(
                                            Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                label = { Text("Low stock ($lowStockCount)") }
                            )
                        }
                    }

                    if (allMeds.isEmpty()) {
                        EmptyStatePanel(
                            icon = Icons.Rounded.Medication,
                            title = "No medicines yet",
                            subtitle = "Save your regular medicines and prices once to create bills in a single tap.",
                            actionLabel = "Add first medicine",
                            onAction = {
                                editingMedicine = null
                                showEditorSheet = true
                            }
                        )
                    } else if (filtered.isEmpty()) {
                        EmptyStatePanel(
                            icon = Icons.Rounded.Search,
                            title = "No matching medicines",
                            subtitle = "Try a different search or clear the filter."
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 6.dp,
                                bottom = 96.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.id }) { medicine ->
                                MedicineCatalogCard(
                                    medicine = medicine,
                                    onEdit = {
                                        editingMedicine = medicine
                                        showEditorSheet = true
                                    },
                                    onDelete = { pendingDelete = medicine }
                                )
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                editingMedicine = null
                showEditorSheet = true
            },
            icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
            text = { Text("Add Medicine") },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_medicine_fab")
        )
    }

    if (showEditorSheet) {
        MedicineEditorSheet(
            existing = editingMedicine,
            onSave = { name, packUnit, price, stockQty ->
                onSaveMedicine(
                    editingMedicine?.id,
                    name,
                    packUnit,
                    price,
                    stockQty
                ) {
                    showEditorSheet = false
                    editingMedicine = null
                }
            },
            onDismiss = {
                showEditorSheet = false
                editingMedicine = null
            }
        )
    }

    pendingDelete?.let { med ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete medicine?") },
            text = { Text("Remove \"${med.name}\" from your saved medicine list?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteMedicine(med.id)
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
private fun MedicineCatalogCard(
    medicine: Medicine,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isLowStock = medicine.stockQty in 1L..5L
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp),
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
                    Surface(
                        color = when {
                            isLowStock -> MaterialTheme.colorScheme.tertiaryContainer
                            medicine.stockQty > 0L -> MaterialTheme.colorScheme.surfaceVariant
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        },
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (medicine.stockQty > 0L) "Stock: ${medicine.stockQty}" else "No stock set",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isLowStock) MaterialTheme.colorScheme.onTertiaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = BillFormatters.formatInr(medicine.price),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.cd_edit),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MedicineEditorSheet(
    existing: Medicine?,
    onSave: (name: String, packUnit: String, price: Double, stockQty: Long) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var packUnit by remember(existing) { mutableStateOf(existing?.packUnit ?: "Strip of 10") }
    var priceText by remember(existing) {
        mutableStateOf(existing?.let { BillFormatters.formatPlainPrice(it.price) } ?: "")
    }
    var stockText by remember(existing) {
        mutableStateOf(if (existing != null && existing.stockQty > 0L) existing.stockQty.toString() else "")
    }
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
                text = if (existing == null) stringResource(R.string.add_medicine)
                else stringResource(R.string.edit_medicine),
                style = MaterialTheme.typography.headlineSmall
            )

            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 80) name = it; error = null },
                label = { Text("Medicine name *") },
                placeholder = { Text("e.g. Dolo 650, Pan-D") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("medicine_name_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it.filter { ch -> ch.isDigit() || ch == '.' }; error = null },
                    label = { Text("Price (₹) *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("medicine_price_input")
                )
                OutlinedTextField(
                    value = stockText,
                    onValueChange = { stockText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Stock qty") },
                    placeholder = { Text("Optional") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("medicine_stock_input")
                )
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
                CommonPackUnits.forEach { unit ->
                    FilterChip(
                        selected = packUnit == unit,
                        onClick = { packUnit = unit },
                        label = { Text(unit) }
                    )
                }
            }
            OutlinedTextField(
                value = packUnit,
                onValueChange = { if (it.length <= 30) packUnit = it },
                label = { Text("Custom pack / unit") },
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
                    val stock = stockText.toLongOrNull() ?: 0L
                    when {
                        name.isBlank() -> error = "Enter medicine name."
                        price == null || price < 0.0 -> error = "Enter a valid selling price."
                        else -> onSave(name, packUnit, price, stock.coerceIn(0L, 1_000_000L))
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("save_medicine_button")
            ) {
                Text(
                    text = if (existing == null) "Save Medicine" else "Update Medicine",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
