package io.github.abdurazaaqmohammed.studio;

import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.feature.system.ToolsHubActivity;
import io.github.abdurazaaqmohammed.privilege.internal.RootManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

/** Desktop regression/stress fixture; not a device or emulator benchmark. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "ar-rSA-w360dp-h800dp-night-xhdpi")
public class ToolsHubTimingTest {
    @Test public void sampleLaunchAndRecordColdProbeContention() throws Exception {
        var app = ApplicationProvider.getApplicationContext();
        var manager = RootManager.getInstance(app);
        var value = RootManager.class.getDeclaredField("rootAvailable");
        var lockField = RootManager.class.getDeclaredField("rootProbeLock");
        value.setAccessible(true);
        lockField.setAccessible(true);
        value.set(manager, false);
        var catalog = io.github.abdurazaaqmohammed.plugins.packs.PackCatalog.loadAsset(app);
        var prefs = app.getSharedPreferences("tool_packs", 0).edit();
        for (var pack : catalog.stream().limit(3).toList()) {
            prefs.putInt("pack_" + pack.id + "_version", pack.version);
            io.github.abdurazaaqmohammed.plugins.packs.PackManager.packFile(app, pack.id).createNewFile();
        }
        prefs.commit();
        var cache = ToolsHubActivity.class.getDeclaredField("sCachedCatalog");
        cache.setAccessible(true);
        cache.set(null, catalog);
        try (var ignored = ActivityScenario.launch(ToolsHubActivity.class)) { }
        var factory = Class.forName("java.lang.management.ManagementFactory");
        var bean = factory.getMethod("getThreadMXBean").invoke(null);
        var kind = Class.forName("com.sun.management.ThreadMXBean");
        kind.getMethod("setThreadAllocatedMemoryEnabled", boolean.class).invoke(bean, true);
        var counter = kind.getMethod("getThreadAllocatedBytes", long.class);
        java.util.function.LongSupplier allocated = () -> {
            try { return (long) counter.invoke(bean, Thread.currentThread().getId()); }
            catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
        };
        try (var warm = ActivityScenario.launch(ToolsHubActivity.class)) {
            warm.onActivity(a -> {
                var root = a.getWindow().getDecorView();
                RecyclerView grid = a.findViewById(R.id.tools_grid);
                long alloc = allocated.getAsLong();
                long start = System.nanoTime();
                root.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, 720, 1600);
                System.out.printf("HUB warm layout wall-ms=%.2f UI-allocated-bytes=%d adapter-rows=%d mounted-views=%d%n",
                        (System.nanoTime() - start) / 1e6, allocated.getAsLong() - alloc,
                        grid.getAdapter().getItemCount(), grid.getChildCount());
                assertTrue(grid.getChildCount() < grid.getAdapter().getItemCount());
                var query = (android.widget.EditText) a.findViewById(R.id.tools_search);
                var changes = new AtomicInteger();
                grid.getAdapter().registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
                    @Override public void onChanged() { changes.incrementAndGet(); }
                });
                long qTime = System.nanoTime(), qAlloc = allocated.getAsLong();
                query.setText("x");
                query.setText("xm");
                query.setText("xml");
                assertEquals(0, changes.get());
                int mountedBefore = grid.getChildCount();
                var main = (org.robolectric.shadows.ShadowLooper) org.robolectric.shadow.api.Shadow.extract(android.os.Looper.getMainLooper());
                main.idleFor(java.time.Duration.ofMillis(200));
                assertTrue(changes.get() >= 1);
                assertTrue("typing caused more than one refresh beyond possible catalog callback", changes.get() <= 2);
                assertTrue(grid.getAdapter().getItemCount() < 20);
                System.out.printf(java.util.Locale.ROOT, "HUB 3-key burst wall-ms=%.2f UI-allocated-bytes=%d refreshes=%d previously-mounted=%d%n",
                        (System.nanoTime() - qTime) / 1e6, allocated.getAsLong() - qAlloc, changes.get(), mountedBefore);
            });
        }
        Object lock = lockField.get(manager);
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var worker = new Thread(() -> {
            synchronized (lock) {
                try {
                    value.set(manager, null);
                    holding.countDown();
                    if (!release.await(6, TimeUnit.SECONDS)) throw new AssertionError("UI waited on the probe lock");
                    value.set(manager, false);
                } catch (ReflectiveOperationException | InterruptedException e) { throw new AssertionError(e); }
            }
        }, "simulated-existing-root-check");
        worker.start();
        assertTrue(holding.await(2, TimeUnit.SECONDS));
        long started = System.nanoTime();
        try (var launched = ActivityScenario.launch(ToolsHubActivity.class)) {
            launched.onActivity(a -> assertNotNull(a.findViewById(R.id.tools_grid)));
            assertEquals("probe lock was released before activity opened", 1, release.getCount());
            assertTrue(worker.isAlive());
            System.out.printf(java.util.Locale.ROOT, "HUB open with cold probe lock held wall-ms=%.2f%n", (System.nanoTime() - started) / 1e6);
        } finally { release.countDown(); worker.join(5000); }
    }
}
