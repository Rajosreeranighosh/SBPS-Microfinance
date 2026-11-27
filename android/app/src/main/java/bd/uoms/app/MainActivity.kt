package bd.uoms.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { UomsApp() }
    }
}

private data class Module(val bn: String, val en: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UomsApp() {
    var bengali by remember { mutableStateOf(true) }
    val modules = listOf(
        Module("সদস্য ব্যবস্থাপনা", "Members", Icons.Default.People),
        Module("সঞ্চয়", "Savings", Icons.Default.Savings),
        Module("ঋণ ব্যবস্থাপনা", "Loans", Icons.Default.AccountBalance),
        Module("কিস্তি আদায়", "Collections", Icons.Default.Payments),
        Module("হিসাবরক্ষণ", "Accounting", Icons.Default.Calculate),
        Module("শাখা ও কর্মী", "Branches & Staff", Icons.Default.Business),
        Module("রিপোর্ট", "Reports", Icons.Default.Assessment),
        Module("সেটিংস", "Settings", Icons.Default.Settings)
    )
    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("UOMS", style = MaterialTheme.typography.titleLarge)
                            Text(
                                if (bengali) "ইউনিভার্সাল অর্গানাইজেশন ম্যানেজমেন্ট"
                                else "Universal Organization Management",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    },
                    actions = {
                        TextButton(onClick = { bengali = !bengali }) {
                            Text(if (bengali) "EN" else "বাংলা")
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                        Text(if (bengali) "আজকের সারসংক্ষেপ" else "Today's overview", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            SummaryValue(if (bengali) "মোট সদস্য" else "Members", "—")
                            SummaryValue(if (bengali) "আজকের আদায়" else "Collected today", "৳ —")
                            SummaryValue(if (bengali) "বকেয়া ঋণ" else "Loan due", "৳ —")
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (bengali) "অফলাইন-প্রথম • সিঙ্ক সংযোগ প্রস্তুত করা হচ্ছে"
                        else "Offline-first • Sync connection not configured",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(if (bengali) "সেবা ও কার্যক্রম" else "Services & operations", style = MaterialTheme.typography.titleMedium)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(modules) { module ->
                        ElevatedCard(onClick = { /* Module screens are added in subsequent milestones. */ }) {
                            Column(
                                Modifier.fillMaxWidth().padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(module.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(if (bengali) module.bn else module.en, style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
