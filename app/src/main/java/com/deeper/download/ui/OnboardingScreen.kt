package com.deeper.download.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.deeper.download.R
import com.deeper.download.core.ONBOARDING_PAGES
import com.deeper.download.core.OnboardingPage
import com.deeper.download.core.clampOnboardingPage
import com.deeper.download.core.isLastOnboardingPage
import com.deeper.download.core.nextOnboardingPage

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
 * The one brand moment: a single progress arc drawn in code on the navy
 * surface, with the Deeper logo at its centre. The arc's sweep is the
 * page progress (one third per page), drawn only with Deeper colours
 * and tokens — no raster art, no extra decoration.
 */
@Composable
private fun OnboardingHero(pageIndex: Int) {
    val c = Deeper.colors
    Box(
        Modifier.size(DeeperTokens.IconXLarge * 4f),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = DeeperTokens.Space8.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = c.surfaceVariant,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke,
            )
            val fraction = (pageIndex + 1).toFloat() / ONBOARDING_PAGES.size.toFloat()
            drawArc(
                color = c.primary,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                style = stroke,
            )
        }
        DeeperLogo(MinTouch)
    }
}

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
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding().padding(horizontal = DeeperTokens.Space24),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (!last) {
                TextButton(onClick = onDone) { Text(stringResource(R.string.onboarding_skip)) }
            } else {
                Spacer(Modifier.height(MinTouch))
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            OnboardingHero(pageIndex)
            Spacer(Modifier.height(DeeperTokens.Space32))
            Text(
                pageTitle(page),
                style = MaterialTheme.typography.headlineSmall,
                color = c.textPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(DeeperTokens.Space12))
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
                Box(
                    Modifier.padding(horizontal = DeeperTokens.Space4)
                        .size(if (i == pageIndex) DeeperTokens.Space12 else DeeperTokens.Space8)
                        .clip(CircleShape)
                        .background(if (i == pageIndex) c.primary else c.border),
                )
            }
        }
        Spacer(Modifier.height(DeeperTokens.Space20))
        PrimaryButton(
            text = stringResource(if (last) R.string.onboarding_start else R.string.onboarding_next),
            onClick = {
                val next = nextOnboardingPage(pageIndex)
                if (next == null) onDone() else index = next
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(DeeperTokens.Space16))
    }
}
