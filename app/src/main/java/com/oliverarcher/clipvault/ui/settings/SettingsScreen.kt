package com.oliverarcher.clipvault.ui.settings

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val webDavUrl by viewModel.webDavUrl.collectAsStateWithLifecycle()
    val webDavUser by viewModel.webDavUser.collectAsStateWithLifecycle()
    val webDavPassword by viewModel.webDavPassword.collectAsStateWithLifecycle()
    val cloudApiUrl by viewModel.cloudApiUrl.collectAsStateWithLifecycle()
    val cloudApiKey by viewModel.cloudApiKey.collectAsStateWithLifecycle()
    val cloudModel by viewModel.cloudModel.collectAsStateWithLifecycle()
    val modelStatus by viewModel.modelStatus.collectAsStateWithLifecycle()

    val llmPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importModel(it) }
    }
    val mmprojPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importModel(it) }
    }
    val webDavTestResult by viewModel.webDavTestResult.collectAsStateWithLifecycle()
    val apiTestResult by viewModel.apiTestResult.collectAsStateWithLifecycle()
    val syncResult by viewModel.syncResult.collectAsStateWithLifecycle()
    val isTesting by viewModel.isTesting.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()

    var webDavPwdVisible by remember { mutableStateOf(false) }
    var apiKeyVisible by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // ===== WebDAV 同步 =====
            SectionHeader("WebDAV 同步", Icons.Filled.Cloud)

            TextField(
                value = webDavUrl,
                onValueChange = viewModel::setWebDavUrl,
                label = { Text("服务器地址") },
                placeholder = { Text("https://example.com/dav") },
                singleLine = true,
                shape = com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape,
                colors = com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = webDavUser,
                onValueChange = viewModel::setWebDavUser,
                label = { Text("用户名") },
                singleLine = true,
                shape = com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape,
                colors = com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = webDavPassword,
                onValueChange = viewModel::setWebDavPassword,
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = if (webDavPwdVisible) VisualTransformation.None
                    else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { webDavPwdVisible = !webDavPwdVisible }) {
                        Icon(
                            if (webDavPwdVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                            contentDescription = if (webDavPwdVisible) "隐藏密码" else "显示密码",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                shape = com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape,
                colors = com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        viewModel.saveWebDavConfig()
                        viewModel.testWebDavConnection()
                    },
                    enabled = !isTesting
                ) { Text("保存并测试") }
                OutlinedButton(
                    onClick = { viewModel.triggerSync() },
                    enabled = !isSyncing && webDavUrl.isNotBlank()
                ) { if (isSyncing) Text("同步中...") else Text("立即同步") }
            }

            webDavTestResult?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall,
                    color = if (msg.startsWith("连接成功")) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.error)
            }

            syncResult?.let { msg ->
                Text("同步结果: $msg", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }

            HorizontalDivider()

            // ===== AI API =====
            SectionHeader("云端 AI API", Icons.Filled.Psychology)

            TextField(
                value = cloudApiUrl,
                onValueChange = viewModel::setCloudApiUrl,
                label = { Text("API 地址") },
                placeholder = { Text("http://192.168.1.x:8000，v1 会自动补全") },
                singleLine = true,
                shape = com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape,
                colors = com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = cloudApiKey,
                onValueChange = viewModel::setCloudApiKey,
                label = { Text("API Key") },
                singleLine = true,
                visualTransformation = if (apiKeyVisible) VisualTransformation.None
                    else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                        Icon(
                            if (apiKeyVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                            contentDescription = if (apiKeyVisible) "隐藏 Key" else "显示 Key",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                shape = com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape,
                colors = com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = cloudModel,
                onValueChange = viewModel::setCloudModel,
                label = { Text("模型名称") },
                placeholder = { Text("mimo-v2.5 / qwen3-vl") },
                singleLine = true,
                shape = com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape,
                colors = com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = ImeAction.Done
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    viewModel.saveApiConfig()
                    viewModel.testApiConnection()
                },
                enabled = !isTesting
            ) { Text("保存并测试") }

            apiTestResult?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall,
                    color = if (msg.startsWith("连接成功")) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.error)
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader("端侧 AI 模型", Icons.Filled.Psychology)
                ModelFileButton(
                    label = "语言模型",
                    modelName = "MiniCPM-V-4_6-Q4_K_M",
                    sizeText = "504M",
                    ready = modelStatus.llmReady,
                    enabled = !modelStatus.importing,
                    onClick = { llmPicker.launch(arrayOf("*/*")) }
                )
                ModelFileButton(
                    label = "视觉投影器",
                    modelName = "mmproj-model-f16",
                    sizeText = "1.03G",
                    ready = modelStatus.mmprojReady,
                    enabled = !modelStatus.importing,
                    onClick = { mmprojPicker.launch(arrayOf("*/*")) }
                )
                if (modelStatus.importing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                modelStatus.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }

            HorizontalDivider()

            // icons8 是图标素材的提供方，依照其使用条款保留来源标识。
            Text(
                "图标来自 icons8.com",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ModelFileButton(
    label: String,
    modelName: String,
    sizeText: String,
    ready: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("$label  $modelName", style = MaterialTheme.typography.bodyMedium,
            maxLines = 1, modifier = Modifier.weight(1f))
        Text("$sizeText  ${if (ready) "就绪" else "未就绪"}",
            style = MaterialTheme.typography.labelMedium,
            color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionHeader(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp))
        Text(title, style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
    }
}
