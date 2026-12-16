package io.github.abdurazaaqmohammed.feature.system;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.privilege.api.PrivilegeManager;

/** Built-in tool metadata shared by the hub, sidebar and launcher shortcuts. */
public final class ToolRegistry {
    public record ToolItem(String id, String title, String subtitle, int iconRes, String category) {}

    /**
     * @param defaultSidebar when true the tool ships in that sidebar section;
     *                       when false it is hub-only and only appears after
     *                       the user adds it explicitly (see
     *                       {@code SidebarToolSelection#PREF_ADDED_TOOLS}).
     */
    private record Definition(String id, int title, int subtitle, int icon, int category,
                              String sidebarSection, boolean defaultSidebar, boolean rootOnly) {
        ToolItem localize(Context context) {
            return new ToolItem(id, context.getString(title), context.getString(subtitle), icon,
                    context.getString(category));
        }
    }

    private static final List<Definition> DEFINITIONS = List.of(
            new Definition("screen_ocr", R.string.screen_ocr_title, R.string.screen_ocr_subtitle,
                    R.drawable.screen_ocr_24px, R.string.cat_text, "tools", false, false),
            new Definition("extract", R.string.sidebar_extract, R.string.tool_extract_subtitle,
                    R.drawable.baseline_folder_zip_24, R.string.cat_storage, "tools", true, false),
            new Definition("documents", R.string.docs_tool_title, R.string.docs_tool_subtitle,
                    R.drawable.folder_24px, R.string.cat_storage, "tools", true, false),
            new Definition("recycle_bin", R.string.recycle_bin, R.string.tool_recycle_subtitle,
                    R.drawable.baseline_delete_24, R.string.cat_storage, "tools", true, false),
            new Definition("storagemanager", R.string.storage_manager, R.string.storage_subtitle,
                    R.drawable.archive_24px, R.string.cat_storage, null, false, false),
            new Definition("ftp_server", R.string.ftp_server, R.string.tool_ftp_subtitle,
                    R.drawable.cloud_upload_24px, R.string.cat_network, "tools", true, false),
            new Definition("network_client", R.string.network_connections, R.string.tool_network_subtitle,
                    R.drawable.cloud_download_24px, R.string.cat_network, "tools", true, false),
            new Definition("wifi", R.string.wifi_manager, R.string.wifi_subtitle,
                    R.drawable.wifi_24px, R.string.cat_network, "plugins", false, false),
            new Definition("ai_agent", R.string.ai_agent_title, R.string.ai_agent_subtitle,
                    R.drawable.ic_studio_mark, R.string.cat_network, "plugins", true, false),
            new Definition("project_tools", R.string.tools_title, R.string.tools_sub,
                    R.drawable.ic_format_code_mt, R.string.cat_network, "plugins", true, false),
            new Definition("decompile_engine", R.string.decompile_title, R.string.decompile_sub,
                    R.drawable.ic_decompile_engine, R.string.cat_network, "plugins", true, false),
            new Definition("manifest_editor", R.string.manifest_title, R.string.manifest_sub,
                    R.drawable.apk_document_24px, R.string.cat_network, "plugins", true, false),
            new Definition("edit_app", R.string.edit_app_title, R.string.edit_app_sub,
                    R.drawable.edit_24px, R.string.cat_network, "plugins", true, false),
            new Definition("project_browser", R.string.project_browser_title, R.string.project_browser_subtitle,
                    R.drawable.ic_class, R.string.cat_network, "plugins", false, false),
            new Definition("error_log", R.string.error_log_title, R.string.error_log_subtitle,
                    R.drawable.ic_inspect, R.string.cat_network, "plugins", true, false),
            new Definition("resource_editor", R.string.resource_editor_title, R.string.resource_editor_subtitle,
                    R.drawable.image_24px, R.string.cat_network, "plugins", false, false),
            new Definition("mcp_server", R.string.mcp_server, R.string.mcp_subtitle,
                    R.drawable.ic_link_24, R.string.cat_network, "plugins", true, false),
            new Definition("sqlite_editor", R.string.sqlite_viewer, R.string.tool_sqlite_subtitle,
                    R.drawable.ic_database_24px, R.string.cat_storage, "tools", false, false),
            new Definition("partition_dumper", R.string.tool_partition_dumper, R.string.tool_partition_dumper_subtitle,
                    R.drawable.ic_disk_drive_24px, R.string.cat_device, "tools", false, false),
            new Definition("app_ops", R.string.app_ops, R.string.app_ops_subtitle,
                    R.drawable.ic_shield_24, R.string.cat_device, "tools", false, false),
            new Definition("set_edit", R.string.set_edit, R.string.set_edit_subtitle,
                    R.drawable.baseline_settings_24, R.string.cat_device, "tools", false, false),
            new Definition("process_monitor", R.string.process_monitor_title, R.string.process_monitor_subtitle,
                    R.drawable.ic_preview_monitor_24, R.string.cat_device, "tools", false, false),
            new Definition("command_shell", R.string.command_shell, R.string.command_shell_subtitle,
                    R.drawable.ic_shell, R.string.cat_device, "tools", true, false),
            new Definition("system_check", R.string.tool_system_title, R.string.tool_system_subtitle,
                    R.drawable.baseline_info_24, R.string.cat_device, "tools", true, false),
            new Definition("logcat", R.string.sidebar_logcat, R.string.logcat_subtitle,
                    R.drawable.terminal_24px, R.string.cat_device, "plugins", true, false),
            new Definition("layout", R.string.sidebar_layout_inspector, R.string.tool_layout_subtitle,
                    R.drawable.jump_to_element_24px, R.string.cat_device, "plugins", true, false),
            new Definition("frida_console", R.string.frida_console, R.string.frida_console_subtitle,
                    R.drawable.ic_java_mt, R.string.cat_device, "plugins", false, true),
            new Definition("jiagu_dumper", R.string.jiagu_dumper_title, R.string.jiagu_dumper_subtitle,
                    R.drawable.ic_compress_code_mt, R.string.cat_device, null, false, true),
            new Definition("color_picker", R.string.color_picker, R.string.tool_color_subtitle,
                    R.drawable.colorize_24px, R.string.cat_media, "plugins", true, false),
            new Definition("file_crypto", R.string.file_crypto_title, R.string.file_crypto_subtitle,
                    R.drawable.lock_24px, R.string.cat_storage, null, false, false),
            new Definition("web_preview_studio", R.string.web_preview_studio_title, R.string.web_preview_studio_subtitle,
                    R.drawable.ic_web_browser_code_24, R.string.cat_web_preview, "tools", true, false),
            new Definition("web_live_reload", R.string.tool_web_live_reload_title, R.string.tool_web_live_reload_subtitle,
                    R.drawable.ic_rotate_cw_24, R.string.cat_web_preview, "tools", false, false),
            new Definition("web_responsive_inspector", R.string.tool_web_responsive_title, R.string.tool_web_responsive_subtitle,
                    R.drawable.ic_web_devices_24, R.string.cat_web_preview, "tools", false, false),
            new Definition("web_js_console", R.string.tool_web_console_title, R.string.tool_web_console_subtitle,
                    R.drawable.ic_eruda_devtools_24, R.string.cat_web_preview, "tools", false, false),
            new Definition("web_project_preview", R.string.tool_web_project_preview_title, R.string.tool_web_project_preview_subtitle,
                    R.drawable.ic_web_layers_24, R.string.cat_web_preview, "tools", false, false),
            new Definition("studio_bg", R.string.studio_bg_title, R.string.studio_bg_subtitle,
                    R.drawable.ic_tune_24, R.string.cat_device, "tools", true, false),
            new Definition("studio_apps", R.string.studio_apps_title, R.string.studio_apps_subtitle,
                    R.drawable.ic_android_24, R.string.cat_device, "tools", true, false),
            new Definition("studio_offline_layout", R.string.offline_layout_title, R.string.offline_layout_subtitle,
                    R.drawable.jump_to_element_24px, R.string.cat_storage, "tools", false, false),
            new Definition("studio_problems", R.string.studio_problems_title, R.string.studio_problems_subtitle,
                    R.drawable.ic_circle_exclamation_24, R.string.cat_device, "tools", true, false),
            new Definition("studio_themes", R.string.studio_themes_title, R.string.studio_themes_subtitle,
                    R.drawable.ic_night_mode, R.string.cat_device, "tools", true, false),
            new Definition("video_editor", R.string.studio_editor_title, R.string.studio_editor_tool_sub,
                    R.drawable.video_24px, R.string.cat_media, "tools", true, false),
            new Definition("tools_hub_all", R.string.studio_all_tools_title, R.string.studio_all_tools_subtitle,
                    R.drawable.ic_grid, R.string.cat_device, "tools", true, false));

    private ToolRegistry() {}

    public static List<ToolItem> getTools(Context context) {
        List<ToolItem> tools = new ArrayList<>();
        for (Definition definition : DEFINITIONS) tools.add(definition.localize(context));
        return tools;
    }

    public static List<ToolItem> visibleTools(Context context) {
        return visibleTools(context, PrivilegeManager.Root.isRootAvailableCached(context));
    }

    static List<ToolItem> visibleTools(Context context, boolean root) {
        List<ToolItem> tools = new ArrayList<>();
        for (Definition definition : DEFINITIONS) {
            if (!definition.rootOnly || root) tools.add(definition.localize(context));
        }
        return tools;
    }

    /** Default (shipped) sidebar IDs for a section; hub-only tools are added explicitly. */
    public static List<String> sidebarIds(String section) {
        List<String> ids = new ArrayList<>();
        if ("tools".equals(section)) ids.add("tools");
        for (Definition definition : DEFINITIONS) {
            if (section.equals(definition.sidebarSection) && definition.defaultSidebar) ids.add(definition.id);
        }
        return ids;
    }

    /**
     * True when the tool ships in a sidebar section by default. Hub-only tools
     * (e.g. screen_ocr, wifi) return false even though they still belong to
     * their section once the user adds them explicitly.
     */
    public static boolean isDefaultSidebarTool(String id) {
        String canonical = canonicalId(id);
        for (Definition definition : DEFINITIONS) {
            if (definition.id.equals(canonical)) return definition.defaultSidebar;
        }
        return false;
    }

    public static boolean isInSidebarSection(String id, String section) {
        String canonical = canonicalId(id);
        if ("tools".equals(canonical)) return "tools".equals(section);
        for (Definition definition : DEFINITIONS) {
            if (definition.id.equals(canonical)) return section.equals(definition.sidebarSection);
        }
        return false;
    }

    /** Shipped sidebar section of a tool, or null when it has none (e.g. storagemanager, adb). */
    public static String sidebarSectionOf(String id) {
        String canonical = canonicalId(id);
        for (Definition definition : DEFINITIONS) {
            if (definition.id.equals(canonical)) return definition.sidebarSection;
        }
        return null;
    }

    public static boolean isAvailable(Context context, String id) {
        String canonical = canonicalId(id);
        for (Definition definition : DEFINITIONS) {
            if (definition.id.equals(canonical)) {
                return !definition.rootOnly || PrivilegeManager.Root.isRootAvailable(context);
            }
        }
        return false;
    }

    public static ToolItem findById(Context context, String id) {
        String canonical = canonicalId(id);
        for (Definition definition : DEFINITIONS) {
            if (definition.id.equals(canonical)) return definition.localize(context);
        }
        return null;
    }

    /** Aliases used by older hub entries and saved network-client sidebar rows. */
    public static String canonicalId(String id) {
        if (id == null) return "";
        return switch (id) {
            case "wifimanager" -> "wifi";
            case "mcpserver" -> "mcp_server";
            case "frida" -> "frida_console";
            case "partitiondumper" -> "partition_dumper";
            case "commandshell" -> "command_shell";
            case "setedit" -> "set_edit";
            case "jiagudumper" -> "jiagu_dumper";
            case "ftp_client", "webdav_client", "smb_client" -> "network_client";
            default -> id;
        };
    }

    public static String[] categoriesInOrder(Context context) {
        return new String[]{context.getString(R.string.cat_web_preview),
                context.getString(R.string.cat_text), context.getString(R.string.cat_storage),
                context.getString(R.string.cat_network), context.getString(R.string.cat_device),
                context.getString(R.string.cat_media), context.getString(R.string.cat_math),
                context.getString(R.string.cat_time), context.getString(R.string.cat_rand)};
    }

    public static String localizeCategory(Context context, String category) {
        int resource = switch (category) {
            case "Web Preview Studio" -> R.string.cat_web_preview;
            case "Text & Security" -> R.string.cat_text;
            case "Storage & Apps" -> R.string.cat_storage;
            case "Wi-Fi & Network" -> R.string.cat_network;
            case "Device & Hardware" -> R.string.cat_device;
            case "Media & Sound" -> R.string.cat_media;
            case "Math & Finance" -> R.string.cat_math;
            case "Time & Productivity", "General" -> R.string.cat_time;
            case "Random" -> R.string.cat_rand;
            default -> 0;
        };
        return resource == 0 ? category : context.getString(resource);
    }
}
