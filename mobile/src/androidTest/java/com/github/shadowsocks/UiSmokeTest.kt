package com.github.shadowsocks

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UiSmokeTest {
    @Test
    fun launchesMainScreen() {
        ActivityScenario.launch(Shadowsocks::class.java).use {
            onView(withId(R.id.fab)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun launchesProfileManager() {
        ActivityScenario.launch(ProfileManagerActivity::class.java).use {
            onView(withId(R.id.profilesList)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun launchesAboutScreen() {
        ActivityScenario.launch(AboutActivity::class.java).use {
            onView(withId(R.id.aboutWebView)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun launchesAppManager() {
        ActivityScenario.launch(AppManager::class.java).use {
            onView(withId(R.id.loading)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun launchesQuickSwitch() {
        ActivityScenario.launch(ShadowsocksQuickSwitchActivity::class.java).use {
            onView(withId(R.id.profilesList)).check(matches(isDisplayed()))
        }
    }
}
