package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileWriter;
import java.util.List;

import io.github.abdurazaaqmohammed.mcp.McpPathPolicy;
import io.github.abdurazaaqmohammed.mcp.McpPrefs;
import io.github.abdurazaaqmohammed.mcp.McpToolRegistry;

/**
 * Reads the tool list the app really sends, through the same call the chat makes:
 * registry.openAiTools(AssistantTools.groupsFor(screen, openFile)). The three contexts below are
 * the ones the user hit, and each one must carry the decode tool. The lists are also written to a
 * file so they can be quoted from a real run instead of described.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ToolScopeTest {

    private McpToolRegistry registry() {
        Context context = ApplicationProvider.getApplicationContext();
        return new McpToolRegistry(new McpToolContextShim(context));
    }

    /** The registry only needs the context and the path policy, exactly as the settings screen builds it. */
    private static final class McpToolContextShim extends io.github.abdurazaaqmohammed.mcp.McpToolContext {
        McpToolContextShim(Context context) {
            super(context, new McpPathPolicy(McpPrefs.getHome(context), McpPrefs.getRulesJson(context)));
        }
    }

    @Test
    public void everyContextTheUserHitCarriesTheDecodeTool() throws Exception {
        StringBuilder out = new StringBuilder();
        String[][] cases = {
                {"decompile screen", "DecompileEngineActivity", null},
                {"plain file screen", "MainActivity", "/storage/emulated/0/Download/notes.txt"},
                {"chat from anywhere", "AiAgentActivity", null},
        };
        for (String[] c : cases) {
            List<String> names = AssistantTools.toolNames(registry(), c[1], c[2]);
            out.append("== ").append(c[0]).append(" (").append(c[1]).append(", file=").append(c[2]).append(")\n");
            out.append(names.size()).append(" tools: ").append(names).append("\n\n");
            assertTrue(c[0] + " carries mp_dex_decompile", names.contains("mp_dex_decompile"));
            assertTrue(c[0] + " carries mp_project_rebuild", names.contains("mp_project_rebuild"));
        }
        File dump = new File(System.getProperty("java.io.tmpdir", "/tmp"), "toolscope.txt");
        try (FileWriter writer = new FileWriter(dump)) {
            writer.write(out.toString());
        }
    }
}
