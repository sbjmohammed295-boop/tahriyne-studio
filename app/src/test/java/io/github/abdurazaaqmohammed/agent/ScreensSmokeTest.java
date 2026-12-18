package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Every tool screen is opened, empty, with nothing configured and no project loaded, and has to
 * survive it.
 *
 * <p>This is the closest a build machine gets to "open the screen and see": Robolectric builds the
 * activity, runs onCreate and lays the views out. It does not prove the screen looks right or that
 * a button works on his phone, and it does not touch the file system beyond a temp folder. What it
 * does prove is that opening any of these screens with no project, no key and no network does not
 * throw, which is the crash he asked about.</p>
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ScreensSmokeTest {

    private static void opens(Class<? extends android.app.Activity> screen) {
        // An explicit intent: these screens are not launchers, and ActivityScenario's default
        // launcher intent would fail to resolve before the screen ever runs.
        android.content.Intent intent = new android.content.Intent(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(), screen);
        try (ActivityScenario<? extends android.app.Activity> scenario = ActivityScenario.launch(intent)) {
            try {
                scenario.onActivity(activity -> {
                    assertNotNull(activity);
                    assertNotNull("a screen with no content view is a blank crash",
                            activity.findViewById(android.R.id.content));
                });
            } catch (NullPointerException closedItself) {
                // A screen that needs a project says so and finishes on purpose; that is the
                // behaviour being kept, not a crash.
                assertTrue(closedItself.getMessage() == null
                        || closedItself.getMessage().contains("destroyed"));
            }
        }
    }

    @Test
    public void scanReportOpensWithNoPath() {
        opens(ScanReportActivity.class);
    }

    @Test
    public void councilOpensWithNoProviderChosen() {
        opens(CouncilActivity.class);
    }

    @Test
    public void webCheckOpensWithNoUrl() {
        opens(WebCheckActivity.class);
    }

    @Test
    public void agentSettingsOpensWithNoKey() {
        opens(AgentSettingsActivity.class);
    }

    @Test
    public void projectToolsOpensWithNoProject() {
        opens(ProjectToolsActivity.class);
    }

    @Test
    public void smaliMaxOpensWithNoProject() {
        opens(SmaliMaxActivity.class);
    }

    @Test
    public void projectBrowserOpensWithNoProject() {
        opens(ProjectBrowserActivity.class);
    }

    @Test
    public void crashLogOpensWithNothingLogged() {
        opens(CrashLogActivity.class);
    }

    @Test
    public void agentLogOpensWithNothingRunning() {
        opens(AgentLogActivity.class);
    }

    @Test
    public void editPlanOpensWithNoPlan() {
        opens(EditPlanActivity.class);
    }
}
