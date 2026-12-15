package com.alex.pilltime.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.Profile
import com.alex.pilltime.ui.theme.PillTimeTheme
import kotlinx.coroutines.flow.combine

/**
 * 从档案列表里找出当前档案名；找不到时返回 null。
 * 默认档案在数据库里的名称是空串，这里同样返回 null，由界面回退到本地化的"默认档案"。
 */
fun activeProfileName(profiles: List<Profile>, settings: AppSettings?): String? =
    profiles.firstOrNull { it.id == settings?.activeProfileId }
        ?.name
        ?.takeIf { it.isNotBlank() }

/** 当前用药人名称，由 [ActiveProfileProvider] 在应用根部提供；预览里没提供时为 null。 */
val LocalActiveProfileName = compositionLocalOf<String?> { null }

/**
 * 在应用根部收集当前档案名并通过 [LocalActiveProfileName] 下发，
 * 五个主页面共用这一份数据流，切换档案或改名后立即刷新。
 */
@Composable
fun ActiveProfileProvider(content: @Composable () -> Unit) {
    val name by combine(
        ServiceLocator.profileRepository.observeAll(),
        ServiceLocator.settingsRepository.settings
    ) { profiles, settings -> activeProfileName(profiles, settings) }
        .collectAsState(initial = null)

    CompositionLocalProvider(LocalActiveProfileName provides name, content = content)
}

/**
 * 当前用药人胶囊：每个主页面顶部显示当前档案名，点击进入用药人档案页切换。
 */
@Composable
fun ActiveProfileChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ActiveProfileChipContent(
        name = LocalActiveProfileName.current ?: stringResource(R.string.profile_default_name),
        onClick = onClick,
        modifier = modifier
    )
}

/** 胶囊本体：首字圆形头像 + 档案名，整体是一个 48dp 触控目标的按钮。 */
@Composable
private fun ActiveProfileChipContent(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.cd_active_profile, name)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.semantics { contentDescription = description }
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.take(1),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.width(8.dp))
            // 档案名最长 30 字，顶栏空间有限，超出省略
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp)
            )
        }
    }
}

/** 预览：短名与长名各一个，检查胶囊宽度与省略。 */
@Preview(showBackground = true)
@Composable
private fun ActiveProfileChipPreview() {
    PillTimeTheme {
        Row(modifier = Modifier.padding(16.dp)) {
            ActiveProfileChipContent(name = "默认档案", onClick = {})
            Spacer(Modifier.width(16.dp))
            ActiveProfileChipContent(name = "一个非常非常长的用药人档案名称", onClick = {})
        }
    }
}
