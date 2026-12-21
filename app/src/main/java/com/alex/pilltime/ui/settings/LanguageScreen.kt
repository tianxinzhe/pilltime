package com.alex.pilltime.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alex.pilltime.R
import com.alex.pilltime.ui.theme.PillTimeTheme

/**
 * 语言二级页：设置页只留一行摘要，具体选择放到这里。
 * 选中后先写设置再返回，回到设置页时已经显示新语言。
 */
@Composable
fun LanguageRoute(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()

    LanguageScreen(
        currentTag = state.settings.appLanguage,
        onSelect = { tag ->
            viewModel.setLanguage(tag)
            onBack()
        },
        onBack = onBack
    )
}

/** 语言列表：当前项右侧打勾，整行可点。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageScreen(
    currentTag: String,
    onSelect: (String) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.settings_section_language)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "languages") {
                // 与设置页同一套卡面（14dp 圆角、无阴影、细边）
                SettingsCardSurface {
                    appLanguages.forEach { language ->
                        LanguageOptionRow(
                            label = stringResource(language.labelRes),
                            selected = language.tag == currentTag,
                            onClick = { onSelect(language.tag) }
                        )
                    }
                }
            }
        }
    }
}

/** 单条语言：语言名在左，选中项右侧打勾。 */
@Composable
private fun LanguageOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        // 未选中时也占同样宽度，避免文字随打勾左右跳动
        Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = null,
            tint = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                Color.Transparent
            },
            modifier = Modifier.size(24.dp)
        )
    }
}

/** 预览：跟随系统为当前项，主要检查行高与打勾位置。 */
@Preview(showBackground = true, locale = "zh-rCN")
@Composable
private fun LanguageScreenPreview() {
    PillTimeTheme {
        LanguageScreen(
            currentTag = LANGUAGE_SYSTEM,
            onSelect = {},
            onBack = {}
        )
    }
}