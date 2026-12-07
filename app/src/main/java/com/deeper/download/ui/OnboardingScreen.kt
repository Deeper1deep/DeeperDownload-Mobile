package com.deeper.download.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.core.ONBOARDING_PAGES
import com.deeper.download.core.OnboardingPage
import com.deeper.download.core.clampOnboardingPage
import com.deeper.download.core.isLastOnboardingPage
import com.deeper.download.core.nextOnboardingPage

private fun pageIcon(page: OnboardingPage): ImageVector = when (page) {
    OnboardingPage.ABOUT -> Icons.Rounded.Download
    OnboardingPage.PERMISSIONS -> Icons.Rounded.Notifications
    OnboardingPage.PRIVACY -> Icons.Rounded.Lock
}

@Composable
private fun pageTitle(page: OnboardingPage): String = stringResource(
    when (page) {
        OnboardingPage.ABOUT -> R.string.onboarding_about_title
        OnboardingPage.PERMISSIONS -> R.string.onboarding_permissions_title
        OnboardingPage.PRIVACY -> R.string.onboarding_privacy_title
    },
)

@Composable
private fun pageBody(page: OnboardingPage): String = stringResource(
    when (page) {
        OnboardingPage.ABOUT -> R.string.onboarding_about_body
        OnboardingPage.PERMISSIONS -> R.string.onboarding_permissions_body
        OnboardingPage.PRIVACY -> R.string.onboarding_privacy_body
    },
)

/**
 * The first-run intro: three short pages (what the app does, the
 * permissions it will ask for and why, the privacy promise), shown once.
 * Skip and finishing both end it; the caller stores the flag.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val c = Deeper.colors
    var index by rememberSaveable { mutableStateOf(0) }
    val pageIndex = clampOnboardingPage(index)
    val page = ONBOARDING_PAGES[pageIndex]
    val last = isLastOnboardingPage(pageIndex)

    Column(
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding().padding(horizontal = Spacing.xl),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (!last) {
                TextButton(onClick = onDone) { Text(stringResource(R.string.onboarding_skip)) }
            } else {
                Spacer(Modifier.height(IconSizes.xl))
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(140.dp).clip(CircleShape).background(heroBrush()).border(BorderWidth.hairline, c.primary.copy(alpha = 0.3f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(88.dp).clip(CircleShape).background(brandBrush()), contentAlignment = Alignment.Center) {
                    Icon(pageIcon(page), contentDescription = null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(IconSizes.xl))
                }
            }
            Spacer(Modifier.height(28.dp))
            Text(
                pageTitle(page),
                style = MaterialTheme.typography.headlineSmall,
                color = c.textPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Spacing.md))
            Text(
                pageBody(page),
                style = MaterialTheme.typography.bodyLarge,
                color = c.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ONBOARDING_PAGES.indices.forEach { i ->
                val w by androidx.compose.animation.core.animateDpAsState(if (i == pageIndex) 28.dp else 8.dp, androidx.compose.animation.core.tween(250), label = "dot")
                Box(
                    Modifier.padding(horizontal = Spacing.xs).height(8.dp).width(w).clip(CircleShape)
                        .background(if (i == pageIndex) c.primary else c.border),
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        PrimaryButton(
            stringResource(if (last) R.string.onboarding_start else R.string.onboarding_next),
            onClick = {
                val next = nextOnboardingPage(pageIndex)
                if (next == null) onDone() else index = next
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Spacing.lg))
    }
}
