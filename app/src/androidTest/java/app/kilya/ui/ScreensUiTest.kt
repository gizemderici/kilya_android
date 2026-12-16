package app.kilya.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.kilya.R
import app.kilya.domain.model.GoalType
import app.kilya.domain.model.TodayStats
import app.kilya.ui.home.HomeActions
import app.kilya.ui.home.HomeContent
import app.kilya.ui.home.HomeProblem
import app.kilya.ui.home.HomeState
import app.kilya.ui.home.LiveStatus
import app.kilya.ui.onboarding.ConsentContent
import app.kilya.ui.onboarding.ConsentState
import app.kilya.ui.onboarding.GoalsContent
import app.kilya.ui.onboarding.GoalsState
import app.kilya.ui.theme.KilyaTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import app.kilya.ui.device.BackgroundSetupContent
import org.junit.Assert.assertTrue

/** İş 14.3: onboarding adımları ve ana ekranın boş/hata durumları (sahte durumlarla). */
@RunWith(AndroidJUnit4::class)
class ScreensUiTest {

    @get:Rule val compose = createComposeRule()

    private val res = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private fun s(id: Int) = res.getString(id)

    // ---------------------------------------------------------------- Hedef

    @Test
    fun goalsNeedSelectionAndShowDailyTargetForPosture() {
        var state = GoalsState(loading = false)
        val toggled = mutableListOf<GoalType>()
        compose.setContent {
            KilyaTheme { GoalsContent(state, { toggled += it }, {}, {}) }
        }
        compose.onNodeWithText(s(R.string.action_continue)).assertIsNotEnabled()
        compose.onNodeWithText(s(R.string.goals_daily_target)).assertDoesNotExist()

        compose.onNodeWithText(s(R.string.goal_posture)).performClick()
        assertEquals(listOf(GoalType.POSTURE), toggled)
    }

    @Test
    fun selectedPostureGoalEnablesContinueAndShowsStepper() {
        compose.setContent {
            KilyaTheme { GoalsContent(GoalsState(loading = false, selected = setOf(GoalType.POSTURE)), {}, {}, {}) }
        }
        compose.onNodeWithText(s(R.string.goals_daily_target)).assertIsDisplayed()
        compose.onNodeWithText("4 sa").assertIsDisplayed()
        compose.onNodeWithContentDescription(s(R.string.goals_increase)).assertIsEnabled()
        compose.onNodeWithText(s(R.string.action_continue)).assertIsEnabled()
    }

    // ---------------------------------------------------------------- KVKK

    @Test
    fun consentRequiresHealthDataAndFullTextCanBeRead() {
        var health: Boolean? = null
        compose.setContent {
            KilyaTheme { ConsentContent(ConsentState(loading = false), { health = it }, {}, {}) }
        }
        compose.onNodeWithText(s(R.string.consent_continue)).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText(s(R.string.consent_required_hint)).assertExists()

        compose.onNodeWithText(s(R.string.consent_health_title)).performScrollTo().performClick()
        assertEquals(true, health)

        compose.onNodeWithText(s(R.string.consent_health_full), substring = true).assertDoesNotExist()
        // İlk "Metnin tamamını oku" sağlık onayınınki
        compose.onAllNodes(hasText(s(R.string.consent_read_more)))[0].performScrollTo().performClick()
        compose.onNodeWithText("KVKK md. 6", substring = true).assertExists()
    }

    // ---------------------------------------------------------------- Ana ekran (İş 9.4)

    private fun home(state: HomeState, live: LiveStatus, actions: HomeActions) = compose.setContent {
        KilyaTheme { HomeContent(state, live, {}, actions) }
    }

    @Test
    fun homeWithoutDeviceOffersToConnect() {
        var connect = 0
        home(HomeState(loading = false, hasDevice = false), LiveStatus.NOT_TRACKING, HomeActions({ connect++ }, {}, {}))
        compose.onNodeWithText(s(R.string.home_no_device)).assertIsDisplayed()
        compose.onNodeWithText(s(R.string.home_no_device_action)).performClick()
        assertEquals(1, connect)
        compose.onNodeWithText(s(R.string.home_tip_no_data)).assertExists()
        compose.onNodeWithText(s(R.string.home_load_empty)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun homeConsentProblemComesFirstAndLeadsToConsent() {
        var consent = 0
        home(
            HomeState(loading = false, hasDevice = true, problem = HomeProblem.CONSENT_REQUIRED),
            LiveStatus.NEEDS_CALIBRATION,
            HomeActions({}, {}, { consent++ }),
        )
        compose.onNodeWithText(s(R.string.home_problem_consent)).assertIsDisplayed()
        compose.onNodeWithText(s(R.string.home_problem_consent_action)).performClick()
        assertEquals(1, consent)
        compose.onNodeWithText(s(R.string.live_needs_calibration)).assertIsDisplayed()
    }

    @Test
    fun homeOfflineShowsCachedScore() {
        val today = TodayStats(LocalDate.now(), 72, 120, 0.7, 0, null, emptyMap())
        home(
            HomeState(loading = false, hasDevice = true, today = today, problem = HomeProblem.OFFLINE),
            LiveStatus.GOOD,
            HomeActions({}, {}, {}),
        )
        compose.onNodeWithText(s(R.string.home_problem_offline)).assertIsDisplayed()
        compose.onNodeWithContentDescription(res.getString(R.string.home_score_cd, 72)).assertIsDisplayed()
        compose.onNodeWithText(s(R.string.live_good)).assertIsDisplayed()
    }

    // ---- Arka planda çalışma adımı (İş 14.4)

    @Test
    fun backgroundSetupShowsMissingSettingsAndSkips() {
        var opened = 0
        var done = false
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent {
            KilyaTheme {
                BackgroundSetupContent(
                    showAutostart = true, autostart = false, battery = true,
                    onAutostart = { opened++ }, onBattery = {}, onDone = { done = true },
                )
            }
        }
        compose.onNodeWithText(ctx.getString(R.string.background_setup_off)).assertIsDisplayed()
        compose.onNodeWithText(ctx.getString(R.string.background_setup_done)).assertIsDisplayed()
        // Yalnızca kapalı ayarın düğmesi var
        compose.onNodeWithText(ctx.getString(R.string.background_setup_open)).performClick()
        assertEquals(1, opened)
        compose.onNodeWithText(ctx.getString(R.string.background_setup_later)).performScrollTo().performClick()
        assertTrue(done)
    }
}
