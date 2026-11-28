package com.oliverarcher.clipvault.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oliverarcher.clipvault.ui.theme.ClipVaultTextFieldShape
import com.oliverarcher.clipvault.ui.theme.clipVaultTextFieldColors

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
                shape = ClipVaultTextFieldShape,
                colors = clipVaultTextFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = webDavUser,
                onValueChange = viewModel::setWebDavUser,
                label = { Text("用户名") },
                singleLine = true,
                shape = ClipVaultTextFieldShape,
                colors = clipVaultTextFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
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
                shape = ClipVaultTextFieldShape,
                colors = clipVaultTextFieldColors(),
                keyboardOptions = KeyboardOptions(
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
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (msg.startsWith("连接成功")) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
            }

            syncResult?.let { msg ->
                Text(
                    "同步结果: $msg",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            HorizontalDivider()

            // ===== 云端 AI API =====
            SectionHeader("云端 AI API", Icons.Filled.Psychology)

            TextField(
                value = cloudApiUrl,
                onValueChange = viewModel::setCloudApiUrl,
                label = { Text("API 地址") },
                placeholder = { Text("http://192.168.1.x:8000，v1 会自动补全") },
                singleLine = true,
                shape = ClipVaultTextFieldShape,
                colors = clipVaultTextFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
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
                shape = ClipVaultTextFieldShape,
                colors = clipVaultTextFieldColors(),
                keyboardOptions = KeyboardOptions(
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
                shape = ClipVaultTextFieldShape,
                colors = clipVaultTextFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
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
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (msg.startsWith("连接成功")) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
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
private fun SectionHeader(title: String, icon: ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
