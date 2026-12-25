package com.example.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.Bill
import com.example.data.ShopSettings
import com.example.print.PairedPrinter
import com.example.print.ThermalPaperWidth
import com.example.print.ThermalPrinterHelper
import com.example.print.ThermalPrinterPrefs
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThermalPrintSheet(
    bill: Bill,
    shopSettings: ShopSettings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var paperWidth by remember { mutableStateOf(ThermalPrinterPrefs.getPaperWidth(context)) }
    var selectedPrinter by remember { mutableStateOf(ThermalPrinterPrefs.getSavedPrinter(context)) }
    var pairedPrinters by remember { mutableStateOf<List<PairedPrinter>>(emptyList()) }
    var hasBtPermission by remember {
        mutableStateOf(ThermalPrinterHelper.hasBluetoothConnectPermission(context))
    }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isErrorStatus by remember { mutableStateOf(false) }
    var isPrinting by remember { mutableStateOf(false) }

    fun refreshPrinters() {
        ThermalPrinterHelper.getPairedPrinters(context)
            .onSuccess { list ->
                pairedPrinters = list
                if (selectedPrinter == null && list.isNotEmpty()) {
                    selectedPrinter = list.first()
                }
                if (list.isEmpty()) {
                    statusMessage = "No paired Bluetooth printers found. Pair your printer in Android Bluetooth settings first."
                    isErrorStatus = false
                } else {
                    statusMessage = null
                    isErrorStatus = false
                }
            }
            .onFailure { err ->
                pairedPrinters = emptyList()
                statusMessage = err.localizedMessage
                isErrorStatus = true
            }
    }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasBtPermission = granted
        if (granted) {
            refreshPrinters()
        } else {
            statusMessage = "Bluetooth permission denied. You can still use System / USB Print below."
            isErrorStatus = true
        }
    }

    LaunchedEffect(hasBtPermission) {
        if (hasBtPermission) {
            refreshPrinters()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Print,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Thermal Printer", style = MaterialTheme.typography.headlineSmall)
                }
                TextButton(
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("BT Settings")
                }
            }

            Text(
                text = "Paper Roll Size",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThermalPaperWidth.entries.forEach { option ->
                    FilterChip(
                        selected = paperWidth == option,
                        onClick = {
                            paperWidth = option
                            ThermalPrinterPrefs.savePaperWidth(context, option)
                        },
                        label = { Text(option.label) }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Bluetooth ESC/POS Printer",
                    style = MaterialTheme.typography.titleSmall
                )
                IconButton(onClick = {
                    if (!hasBtPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    } else {
                        refreshPrinters()
                    }
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh printers"
                    )
                }
            }

            if (!hasBtPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                OutlinedButton(
                    onClick = { btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("grant_bluetooth_button")
                ) {
                    Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Allow Bluetooth to Select Printer")
                }
            } else if (pairedPrinters.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pairedPrinters.forEach { printer ->
                        val isSelected = selectedPrinter?.address == printer.address
                        Surface(
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.background,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedPrinter = printer
                                    ThermalPrinterPrefs.savePrinter(context, printer)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bluetooth,
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = printer.name,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = printer.address,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            statusMessage?.let { msg ->
                Surface(
                    color = if (isErrorStatus) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isErrorStatus) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    enabled = !isPrinting && selectedPrinter != null && hasBtPermission,
                    onClick = {
                        val target = selectedPrinter ?: return@OutlinedButton
                        ThermalPrinterPrefs.savePrinter(context, target)
                        isPrinting = true
                        statusMessage = null
                        scope.launch {
                            val bytes = ThermalPrinterHelper.buildEscPosTestBytes(shopSettings, paperWidth)
                            ThermalPrinterHelper.printViaBluetooth(context, target.address, bytes)
                                .onSuccess {
                                    statusMessage = "Test slip printed on ${target.name}."
                                    isErrorStatus = false
                                }
                                .onFailure { err ->
                                    statusMessage = err.localizedMessage
                                    isErrorStatus = true
                                }
                            isPrinting = false
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text("Test Print")
                }

                Button(
                    enabled = !isPrinting && selectedPrinter != null && hasBtPermission,
                    onClick = {
                        val target = selectedPrinter ?: return@Button
                        ThermalPrinterPrefs.savePrinter(context, target)
                        isPrinting = true
                        statusMessage = null
                        scope.launch {
                            val bytes = ThermalPrinterHelper.buildEscPosReceiptBytes(bill, shopSettings, paperWidth)
                            ThermalPrinterHelper.printViaBluetooth(context, target.address, bytes)
                                .onSuccess {
                                    statusMessage = "Bill ${bill.billNumber} printed on ${target.name}."
                                    isErrorStatus = false
                                }
                                .onFailure { err ->
                                    statusMessage = err.localizedMessage
                                    isErrorStatus = true
                                }
                            isPrinting = false
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(50.dp)
                        .testTag("bt_print_bill_button")
                ) {
                    if (isPrinting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("BT Print", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    ThermalPrinterHelper.printViaAndroidSystem(context, bill, shopSettings, paperWidth)
                        .onFailure { err ->
                            statusMessage = err.localizedMessage
                            isErrorStatus = true
                        }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("system_print_button")
            ) {
                Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("USB / Wi-Fi / System Print (${paperWidth.mm}mm)")
            }
        }
    }
}
