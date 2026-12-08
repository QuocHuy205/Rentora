package vn.rentora.app.feature

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import vn.rentora.app.feature.account.AccountScreen
import vn.rentora.app.feature.account.AccountThemePreference
import vn.rentora.app.feature.account.AccountViewModel
import vn.rentora.app.feature.account.RentoraAccountScreen
import vn.rentora.app.feature.marketplace.data.MarketDemoModule
import vn.rentora.app.feature.marketplace.presentation.DiscoverScreen
import vn.rentora.app.feature.marketplace.presentation.MarketplaceUiState
import vn.rentora.core.designsystem.RentoraTheme

@Preview(name = "Khám phá · Sáng", locale = "vi-rVN", widthDp = 390, heightDp = 884)
@Composable
private fun DiscoverPreview() {
    val repository = remember { MarketDemoModule.marketplaceRepository() }
    val feed by repository.feed.collectAsState()
    RentoraTheme(darkTheme = false) {
        DiscoverScreen(
            state = MarketplaceUiState(feed), signedIn = false,
            onSearch = {}, onApply = {}, onRefresh = {}, onFilters = {}, onFavorites = {},
            onNotifications = {}, onListing = {}, onFavorite = {},
        )
    }
}

@Preview(name = "Tài khoản · Tối", locale = "vi-rVN", widthDp = 390, heightDp = 884, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun GuestAccountPreview() {
    val model = remember { AccountViewModel() }
    RentoraTheme(darkTheme = true) {
        RentoraAccountScreen(
            screen = AccountScreen.Account, signedIn = false, hostMode = false,
            themePreference = AccountThemePreference.Dark, onThemePreferenceChange = {},
            onScreenChange = {}, onBack = {}, onSignIn = {}, onSwitchMode = {},
            onOpenNotifications = {}, onSignOut = {}, accountModel = model,
        )
    }
}
