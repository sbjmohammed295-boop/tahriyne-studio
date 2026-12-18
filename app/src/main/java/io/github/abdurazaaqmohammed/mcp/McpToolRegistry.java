package io.github.abdurazaaqmohammed.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Declares every MCP tool (name, description, JSON schema) and dispatches
 * tools/call to the implementing classes. Tool names use the mp_ prefix
 * (MP Manager's counterpart of MT Manager's mt_ prefix):
 * mp_file_* files, mp_zip_* archives, mp_apk_* APK analysis and editing.
 */
public class McpToolRegistry {

    private final McpToolContext ctx;
    private final McpFileTools fileTools;
    private final McpZipTools zipTools;
    private final McpApkTools apkTools;
    private final McpNativeTools nativeTools;
    private final McpProjectTools projectTools;
    private final McpHostTools hostTools;
    private final McpArscTools arscTools;

    public McpToolRegistry(McpToolContext ctx) {
        this.ctx = ctx;
        this.fileTools = new McpFileTools(ctx);
        this.zipTools = new McpZipTools(ctx, fileTools);
        this.apkTools = new McpApkTools(ctx);
        this.nativeTools = new McpNativeTools(ctx);
        this.projectTools = new McpProjectTools(ctx);
        this.hostTools = new McpHostTools(ctx);
        this.arscTools = new McpArscTools(ctx);
    }

    public JsonArray listTools() {
        JsonArray tools = new JsonArray();
        for (Map.Entry<String, ToolDef> entry : tools().entrySet()) {
            JsonObject tool = new JsonObject();
            tool.addProperty("name", entry.getKey());
            tool.addProperty("description", entry.getValue().description);
            tool.add("inputSchema", entry.getValue().schema);
            tools.add(tool);
        }
        return tools;
    }

    /**
     * The same tools in the exact shape a strict chat-completions provider accepts.
     * The chat must send this, never {@link #listTools()} directly: MCP's own shape has
     * no "type":"function" wrapper and strict providers reject the whole request for it.
     */
    public JsonArray openAiTools() {
        return McpToolSchema.toOpenAi(listTools());
    }

    // ---------------- scoping ----------------

    /**
     * A screen only pays for the tools it can actually use. The whole registry is 78 tools
     * and a large tools array is dead weight on every single request, so the chat sends the
     * groups that belong to the screen in front of the user plus a small always-on core.
     */
    public static final String GROUP_FILE = "file";
    public static final String GROUP_ZIP = "zip";
    public static final String GROUP_APK = "apk";
    public static final String GROUP_DEX = "dex";

    /**
     * Reading, finding and working in the attached project are needed everywhere, so these are
     * never left out. A screen with no project simply gets a tool that answers "no project"; a
     * screen that has one must never leave the assistant unable to list, read or change it.
     */
    private static final java.util.List<String> CORE = java.util.List.of(
            "mp_file_list_roots", "mp_file_list", "mp_file_read_text", "mp_file_search", "mp_open_file_read",
            "mp_project_info", "mp_project_search", "mp_project_write_text", "mp_project_rebuild",
            "mp_project_scaffold", "mp_plan",
            // Decoding is the first step of every job he asks for, and it used to be missing from
            // any screen that was not the assistant or a project screen: the model then answered
            // that no decompiler exists. Every context carries it now.
            "mp_dex_decompile", "mp_apk_decompile_project");

    public static String groupOf(String name) {
        if (name == null) return GROUP_FILE;
        if (name.equals("mp_dex_decompile") || name.equals("mp_project_info")
                || name.equals("mp_project_search") || name.equals("mp_plan")
                || name.equals("mp_project_write_text") || name.equals("mp_project_rebuild")
                || name.equals("mp_project_scaffold")
                || name.equals("mp_project_build")
                || name.equals("mp_project_build_stop")
                || name.equals("mp_apk_decompile_project")) return GROUP_DEX;
        if (name.startsWith("mp_file_")) return GROUP_FILE;
        if (name.startsWith("mp_zip_")) return GROUP_ZIP;
        if (name.startsWith("mp_apk_")) return GROUP_APK;
        return GROUP_FILE;
    }

    public static java.util.List<String> core() {
        return CORE;
    }

    /** The same strict shape as {@link #openAiTools()}, for one screen, with one-line descriptions. */
    public JsonArray openAiTools(java.util.Collection<String> groups) {
        JsonArray out = new JsonArray();
        for (Map.Entry<String, ToolDef> entry : tools().entrySet()) {
            String name = entry.getKey();
            if (!inScope(name, groups)) continue;
            JsonObject tool = new JsonObject();
            tool.addProperty("name", name);
            tool.addProperty("description", McpToolSchema.brief(entry.getValue().description));
            tool.add("inputSchema", entry.getValue().schema);
            out.add(tool);
        }
        return McpToolSchema.toOpenAi(out);
    }

    private static boolean inScope(String name, java.util.Collection<String> groups) {
        if (CORE.contains(name)) return true;
        if (groups == null || groups.isEmpty()) return true;
        return groups.contains(groupOf(name));
    }

    /** @return the tool result as an MCP CallToolResult, or null when the tool name is unknown. */
    public JsonObject call(String name, JsonObject args) {
        try {
            // A misspelled tool name used to fall through to "ok", which tells the model its call
            // worked when nothing ran. Say plainly that the tool does not exist, and name it.
            if (name == null || !tools().containsKey(name)) {
                return McpJson.errorResult("No tool is called \"" + name + "\". Use one of the names in the"
                        + " tools list; nothing was changed.");
            }
            if (io.github.abdurazaaqmohammed.agent.PlanGate.blocks(name)) {
                return McpJson.errorResult("No plan recorded yet, so this change was not made. Call mp_plan first with the"
                        + " ordered steps, each naming the file and what will change, then call " + name + " again."
                        + " If the request is only to read, use the read tools instead.");
            }
            JsonObject result = dispatch(name, args == null ? new JsonObject() : args);
            if (result == null) {
                return McpJson.textResult("ok");
            }
            return McpJson.textResult((JsonElement) result);
        } catch (McpJson.McpToolException e) {
            return McpJson.errorResult(e.getMessage());
        } catch (OutOfMemoryError e) {
            // The phone gave the app all the heap it will get. Report it as a normal
            // tool error with the step name instead of letting it kill the process.
            try {
                io.github.abdurazaaqmohammed.agent.AgentLog.log(ctx.context,
                        "tool_oom", "Out of memory in tool: " + name + " | args: " + args);
            } catch (Throwable ignored) {
            }
            return McpJson.errorResult("Not enough memory to finish this step (" + name
                    + "). The app stopped before the end of the step, nothing was half-written to the APK. "
                    + "Try a smaller scope (one file or one colour at a time), or close other apps and try again. "
                    + "The step was written to the error log.");
        } catch (Throwable e) {
            // Throwable, not Exception: an Error (e.g. NoSuchMethodError on an
            // older device) must surface as a tool error, not kill the process.
            return McpJson.errorResult("Tool failed: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Records the plan a change is going to follow, or explains what is missing from it. */
    private JsonObject plan(JsonObject args) throws McpJson.McpToolException {
        String text = McpJson.reqStr(args, "plan");
        String files = McpJson.str(args, "files", "");
        String unsure = McpJson.str(args, "unsure", "");
        String problem = io.github.abdurazaaqmohammed.agent.PlanGate.record(text, files, unsure);
        if (problem != null) throw new McpJson.McpToolException(problem);
        JsonObject out = new JsonObject();
        out.addProperty("recorded", true);
        out.addProperty("steps", text.trim().split("\n").length);
        out.addProperty("files", io.github.abdurazaaqmohammed.agent.PlanGate.files());
        out.addProperty("plan", io.github.abdurazaaqmohammed.agent.PlanGate.current());
        out.addProperty("note", "Follow this plan step by step. If a step turns out wrong, say so and record a new plan"
                + " before the next change.");
        return out;
    }

    /**
     * Refuses a model's own write to the file an approved change is waiting on.
     *
     * <p>Otherwise a write tool could apply the same change before he answers, and the preview he is
     * looking at would be a story rather than a gate. Scoped to that one file, so unrelated writes,
     * the editor's own actions and the app's approved write are untouched.</p>
     */
    /** Argument names that carry a path. An indirect writer can use any of them. */
    private static final String[] PATH_ARGS = {"path", "src", "dst", "dest", "output", "source",
            "target", "file", "zip", "into", "folder"};

    /** Mutating tools that write into the project without naming a path argument at all. */
    private static final java.util.Set<String> PROJECT_WRITERS = new java.util.HashSet<>(
            java.util.Arrays.asList("mp_project_rebuild", "mp_project_build", "mp_project_scaffold"));

    private void refuseWriteWhileApprovalWaits(String name, JsonObject args) throws McpJson.McpToolException {
        if (!io.github.abdurazaaqmohammed.agent.PlanGate.isMutating(name)
                && !PROJECT_WRITERS.contains(name)) {
            return;
        }
        if (io.github.abdurazaaqmohammed.agent.AssistantApproval.isApplying()) {
            // The one write the app is making itself passes; anything else does not.
            String allowed = io.github.abdurazaaqmohammed.agent.AssistantApproval.applyingFile();
            String content = McpJson.str(args, "content", "");
            String path = McpJson.str(args, "path", "");
            String target = path == null ? "" : path.replace('\\', '/');
            boolean exact = allowed != null
                    && (target.equals(allowed) || target.endsWith("/" + allowed))
                    && content != null
                    && content.equals(io.github.abdurazaaqmohammed.agent.AssistantApproval.applyingContent());
            if (exact) return;
            throw new McpJson.McpToolException("Only the approved change is being written right now."
                    + " No other write is allowed until it finishes.");
        }
        String project = io.github.abdurazaaqmohammed.agent.AssistantApproval.editingProject();
        if (project == null) project = io.github.abdurazaaqmohammed.agent.AssistantProject.dir(ctx.context);
        if (project == null || project.isEmpty()) return;

        if (PROJECT_WRITERS.contains(name)) {
            throw new McpJson.McpToolException("A change in this project is going through the review"
                    + " flow, so " + name + " is not run until he answers. The approved change is applied"
                    + " by Studio itself.");
        }
        for (String key : PATH_ARGS) {
            String value = McpJson.str(args, key, "");
            if (value == null || value.isEmpty()) continue;
            if (!insideProject(project, value.replace('\\', '/'))) continue;
            String waiting = io.github.abdurazaaqmohammed.agent.AssistantApproval.waitingOnFile();
            throw new McpJson.McpToolException("A change in this project is going through the review flow."
                    + (waiting == null ? "" : " " + waiting + " is waiting for his yes.")
                    + " Nothing may be written from the model until he answers; the approved change is"
                    + " applied by Studio itself. (" + name + " " + key + ")");
        }
    }

    /** True when the target path is inside the project, by canonical path or by relative name. */
    private static boolean insideProject(String projectDir, String target) {
        if (target == null || target.isEmpty()) return false;
        try {
            java.io.File project = new java.io.File(projectDir).getCanonicalFile();
            java.io.File resolved = new java.io.File(target).isAbsolute()
                    ? new java.io.File(target).getCanonicalFile()
                    : new java.io.File(project, target).getCanonicalFile();
            String root = project.getPath();
            String path = resolved.getPath();
            return path.equals(root) || path.startsWith(root + java.io.File.separator);
        } catch (Throwable unresolved) {
            return target.replace('\\', '/').contains(projectDir.replace('\\', '/'));
        }
    }

    private JsonObject dispatch(String name, JsonObject args) throws McpJson.McpToolException {
        refuseWriteWhileApprovalWaits(name, args);
        switch (name) {
            // ---------------- files ----------------
            case "mp_file_list_roots": return fileTools.listRoots(args);
            case "mp_file_list": return fileTools.list(args);
            case "mp_file_info": return fileTools.info(args);
            case "mp_file_read_text": return fileTools.readText(args);
            case "mp_open_file_read": return fileTools.readOpenFile(args);
            case "mp_file_read_bytes": return fileTools.readBytes(args);
            case "mp_file_write_text": return fileTools.writeText(args);
            case "mp_file_write_bytes": return fileTools.writeBytes(args);
            case "mp_file_upload": return fileTools.upload(args);
            case "mp_file_download": return fileTools.download(args);
            case "mp_file_search": return fileTools.search(args);
            case "mp_file_mkdir": return fileTools.mkdir(args);
            case "mp_file_touch": return fileTools.touch(args);
            case "mp_file_copy": return fileTools.copy(args);
            case "mp_file_move": return fileTools.move(args);
            case "mp_file_rename": return fileTools.rename(args);
            case "mp_file_delete": return fileTools.delete(args);
            case "mp_file_append_text": return fileTools.appendText(args);
            case "mp_file_append_bytes": return fileTools.appendBytes(args);
            case "mp_file_replace_text": return fileTools.replaceText(args);
            case "mp_file_patch_bytes": return fileTools.patchBytes(args);
            case "mp_file_truncate_bytes": return fileTools.truncateBytes(args);
            case "mp_file_get_access_policy": return fileTools.accessPolicy(args);
            // ---------------- zip ----------------
            case "mp_zip_list": return zipTools.list(args);
            case "mp_zip_read": return zipTools.read(args);
            case "mp_zip_read_bytes": return zipTools.readBytes(args);
            case "mp_zip_create": return zipTools.create(args);
            case "mp_zip_add_files": return zipTools.addFiles(args);
            case "mp_zip_add_entry": return zipTools.addEntry(args);
            case "mp_zip_delete_entries": return zipTools.deleteEntries(args);
            case "mp_zip_rename_entry": return zipTools.renameEntry(args);
            case "mp_zip_extract": return zipTools.extract(args);
            case "mp_zip_check": return zipTools.check(args);
            // ---------------- apk ----------------
            case "mp_apk_list_installed": return apkTools.listInstalled(args);
            case "mp_apk_install": return apkTools.install(args);
            case "mp_apk_open": return apkTools.open(args);
            case "mp_apk_sessions": return apkTools.sessions(args);
            case "mp_apk_close": return apkTools.closeSession(args);
            case "mp_apk_info": return apkTools.info(args);
            case "mp_apk_manifest": return apkTools.manifest(args);
            case "mp_apk_list_entries": return apkTools.listEntries(args);
            case "mp_apk_read_entry": return apkTools.readEntry(args);
            case "mp_apk_write_entry": return apkTools.writeEntry(args);
            case "mp_apk_delete_entry": return apkTools.deleteEntry(args);
            case "mp_apk_add_files": return apkTools.addFilesToApk(args);
            case "mp_apk_list_strings": return apkTools.listStrings(args);
            case "mp_apk_set_string": return apkTools.setString(args);
            case "mp_apk_set_strings": return apkTools.setStrings(args);
            case "mp_apk_merge_dex": return apkTools.mergeDex(args);
            case "mp_apk_security_scan": return apkTools.securityScan(args);
            case "mp_apk_export_java": return apkTools.exportJava(args);
            case "mp_apk_list_colors": return apkTools.listColors(args);
            case "mp_apk_set_colors": return apkTools.setColors(args);
            case "mp_apk_replace_image": return apkTools.replaceImage(args);
            case "mp_apk_list_classes": return apkTools.listClasses(args);
            case "mp_apk_decompile_class": return apkTools.decompileClass(args);
            case "mp_apk_build": return apkTools.build(args);
            case "mp_apk_sign": return apkTools.sign(args);
            case "mp_apk_verify": return apkTools.verify(args);
            case "mp_apk_design_report": return apkTools.designReport(args);
            case "mp_apk_decompile_project": return projectTools.decompileLight(args);
            case "mp_dex_decompile": return projectTools.decompile(args);
            case "mp_project_info": return projectTools.projectInfo(args);
            case "mp_project_search": return projectTools.search(args);
            case "mp_project_write_text": return projectTools.writeProjectText(args);
            case "mp_project_rebuild": return projectTools.rebuild(args);
            case "mp_project_scaffold": return projectTools.scaffold(args);
            case "mp_project_build": return projectTools.build(args);
            case "mp_project_build_stop": return projectTools.stopBuild(args);
            case "mp_plan": return plan(args);
            case "mp_apk_jiagu_dump": return apkTools.jiaguDump(args);
            case "mp_apk_jiagu_unpack": return apkTools.jiaguUnpack(args);
            case "mp_apk_copy_entry": return apkTools.copyEntry(args);
            case "mp_apk_search_entries": return apkTools.searchEntries(args);
            case "mp_apk_read_signature": return apkTools.readSignature(args);
            case "mp_apk_list_available_apks": return apkTools.listAvailableApks(args);
            case "mp_apk_dex_outline": return apkTools.dexOutline(args);
            case "mp_apk_dex_xref": return apkTools.dexXref(args);
            // ---------------- native libs ----------------
            case "mp_apk_native_inspect": return nativeTools.inspect(args);
            case "mp_apk_native_list_items": return nativeTools.listItems(args);
            case "mp_apk_native_disassemble": return nativeTools.disassemble(args);
            case "mp_apk_native_map_address": return nativeTools.mapAddress(args);
            case "mp_apk_native_xref": return nativeTools.xref(args);
            case "mp_apk_native_control_flow": return nativeTools.controlFlow(args);
            case "mp_apk_native_patch_string": return nativeTools.patchString(args);
            case "mp_apk_native_patch_bytes": return nativeTools.patchBytes(args);
            // ---------------- host build layer ----------------
            case "mp_host_rebuild": return hostTools.rebuild(args);
            case "mp_host_decompile_class": return hostTools.decompileClass(args);
            case "mp_host_ci_handoff": return CiHandoff.handoff(ctx.context, args);
            case "mp_host_arsc_list": return arscTools.list(args);
            case "mp_host_arsc_set_string": return arscTools.setString(args);
            default:
                return null;
        }
    }

    private static class ToolDef {
        final String description;
        final JsonObject schema;

        ToolDef(String description, JsonObject schema) {
            this.description = description;
            this.schema = schema;
        }
    }

    private static JsonObject schema(String... requiredAndProps) {
        return schemaProps(new String[0], requiredAndProps);
    }

    /** props: alternating name, type, description; required: names listed first. */
    private static JsonObject schemaProps(String[] required, String... props) {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();
        for (int i = 0; i + 2 < props.length; i += 3) {
            JsonObject prop = new JsonObject();
            prop.addProperty("type", props[i + 1]);
            prop.addProperty("description", props[i + 2]);
            properties.add(props[i], prop);
        }
        schema.add("properties", properties);
        JsonArray req = new JsonArray();
        for (String r : required) req.add(r);
        schema.add("required", req);
        return schema;
    }

    private Map<String, ToolDef> toolMap;

    private Map<String, ToolDef> tools() {
        if (toolMap != null) return toolMap;
        toolMap = new LinkedHashMap<>();
        String home = ctx.home().getPath();

        // ---------------- files ----------------
        put("mp_file_list_roots",
                "List accessible storage roots, the MCP home folder (always read/write, currently " + home + "),"
                        + " and the user's path rules. Call this first to learn what paths the AI can touch.",
                schema());
        put("mp_file_list",
                "List a directory's entries with type, size and modified date.",
                schemaProps(new String[]{"path"},
                        "path", "string", "Absolute path, or relative to the MCP home folder",
                        "show_hidden", "boolean", "Include hidden files (default false)"));
        put("mp_file_info",
                "Get file/folder details: type, size, dates, permissions and SHA-256 for files.",
                schema("path"));
        put("mp_open_file_read",
                "Read the file the user has open in an editor, in full or in numbered line windows, including a Smali class that has no path on disk. Returns total_lines, has_more and next_start_line; read again with that start_line until has_more is false before judging or changing the file.",
                schemaProps(new String[]{},
                        "start_line", "integer", "1-based first line to return (default 1)",
                        "max_lines", "integer", "Maximum number of lines to return (default 400)"));
        put("mp_file_read_text",
                "Read a text file (UTF-8, up to 10 MiB). A path relative to the attached project is accepted.",
                schemaProps(new String[]{"path"},
                        "path", "string", "File path, absolute or relative to the attached project",
                        "start_line", "integer", "1-based first line to return (default 1)",
                        "max_lines", "integer", "Maximum number of lines to return (default all)"));
        put("mp_file_read_bytes",
                "Read binary data as base64 in pages of at most 64 KiB using offset/length.",
                schemaProps(new String[]{"path"},
                        "path", "string", "File path",
                        "offset", "integer", "Byte offset to start from (default 0)",
                        "length", "integer", "Bytes to read, max 65536 (default 65536)"));
        put("mp_file_write_text",
                "Create or overwrite (or append) a text file. Directories are created as needed. Edits are permanent.",
                schemaProps(new String[]{"path", "content"},
                        "path", "string", "File path",
                        "content", "string", "Full text content to write",
                        "append", "boolean", "Append instead of overwrite (default false)"));
        put("mp_file_write_bytes",
                "Create or overwrite (or append) a binary file from base64. Max 32 MiB per call; chunk with append=true.",
                schemaProps(new String[]{"path", "base64"},
                        "path", "string", "File path",
                        "base64", "string", "base64-encoded content",
                        "append", "boolean", "Append instead of overwrite (default false)"));
        put("mp_file_upload",
                "Upload a file from the AI device to this phone. Same parameters as mp_file_write_bytes.",
                schemaProps(new String[]{"path", "base64"},
                        "path", "string", "Destination path on the phone",
                        "base64", "string", "base64-encoded file content",
                        "append", "boolean", "Append instead of overwrite (default false)"));
        put("mp_file_download",
                "Download a whole file (max 32 MiB) from the phone to the AI device as base64.",
                schema("path"));
        put("mp_file_search",
                "Search file names (and optionally contents) under a folder, with regex, case, size filters.",
                schemaProps(new String[]{"path", "query"},
                        "path", "string", "Folder to search",
                        "query", "string", "Name/content substring or regex",
                        "search_content", "boolean", "Also match file contents (default false)",
                        "regex", "boolean", "Treat query as regex (default false)",
                        "case_sensitive", "boolean", "Match case (default false)",
                        "include_hidden", "boolean", "Include hidden files (default false)",
                        "max_results", "integer", "Stop after this many matches (default 100, max 2000)",
                        "min_size", "integer", "Minimum file size in bytes",
                        "max_size", "integer", "Maximum file size in bytes"));
        put("mp_file_mkdir",
                "Create a directory (parents created too).",
                schema("path"));
        put("mp_file_touch",
                "Create an empty file, or update its modified time if it exists.",
                schema("path"));
        put("mp_file_copy",
                "Copy a file or folder. Fails when the destination exists unless overwrite=true.",
                schemaProps(new String[]{"src", "dst"},
                        "src", "string", "Source path",
                        "dst", "string", "Destination path",
                        "overwrite", "boolean", "Replace existing destination (default false)"));
        put("mp_file_move",
                "Move/rename a file or folder. Fails when the destination exists unless overwrite=true.",
                schemaProps(new String[]{"src", "dst"},
                        "src", "string", "Source path",
                        "dst", "string", "Destination path",
                        "overwrite", "boolean", "Replace existing destination (default false)"));
        put("mp_file_rename",
                "Rename a file or folder within its directory.",
                schemaProps(new String[]{"path", "new_name"},
                        "path", "string", "Path to rename",
                        "new_name", "string", "New plain name (no separators)"));
        put("mp_file_delete",
                "PERMANENTLY delete a file or folder (no recycle bin). Directories need recursive=true.",
                schemaProps(new String[]{"path"},
                        "path", "string", "Path to delete",
                        "recursive", "boolean", "Delete non-empty directories recursively (default false)"));

        // ---------------- zip ----------------
        put("mp_zip_list",
                "List a ZIP/APK archive's entries without extracting (name, sizes, CRC, date).",
                schemaProps(new String[]{"zip"},
                        "zip", "string", "Archive path",
                        "filter", "string", "Only entries whose name contains this substring",
                        "password", "string", "Archive password if encrypted"));
        put("mp_zip_read",
                "Read a text entry from an archive without extracting (max 10 MiB).",
                schemaProps(new String[]{"zip", "entry"},
                        "zip", "string", "Archive path",
                        "entry", "string", "Entry name inside the archive",
                        "password", "string", "Archive password if encrypted"));
        put("mp_zip_read_bytes",
                "Read a binary entry from an archive as base64 (max 32 MiB).",
                schemaProps(new String[]{"zip", "entry"},
                        "zip", "string", "Archive path",
                        "entry", "string", "Entry name inside the archive",
                        "password", "string", "Archive password if encrypted"));
        put("mp_zip_create",
                "Create a new ZIP from files/folders with compression level 0-9 and optional password.",
                schemaProps(new String[]{"zip", "paths"},
                        "zip", "string", "New archive path (must not exist)",
                        "paths", "array", "Files or folders to add",
                        "level", "integer", "Compression level 0-9 (default 5)",
                        "password", "string", "Optional AES-256 password"));
        put("mp_zip_add_files",
                "Add files/folders to an existing (or new) ZIP, replacing same-name entries.",
                schemaProps(new String[]{"zip", "paths"},
                        "zip", "string", "Archive path",
                        "paths", "array", "Files or folders to add",
                        "base_dir", "string", "Folder prefix to store them under (optional)",
                        "level", "integer", "Compression level 0-9 (default 5)",
                        "password", "string", "Archive password if encrypted"));
        put("mp_zip_add_entry",
                "Create/update one entry from text or base64 content (updates ZIP in place).",
                schemaProps(new String[]{"zip", "entry"},
                        "zip", "string", "Archive path",
                        "entry", "string", "Entry name inside the archive",
                        "content", "string", "Text content",
                        "base64", "string", "Or binary content as base64",
                        "level", "integer", "Compression level 0-9 (default 5)",
                        "password", "string", "Archive password if encrypted"));
        put("mp_zip_delete_entries",
                "Delete entries from a ZIP permanently.",
                schemaProps(new String[]{"zip", "entries"},
                        "zip", "string", "Archive path",
                        "entries", "array", "Entry names to delete",
                        "password", "string", "Archive password if encrypted"));
        put("mp_zip_rename_entry",
                "Rename an entry inside a ZIP.",
                schemaProps(new String[]{"zip", "entry", "new_entry"},
                        "zip", "string", "Archive path",
                        "entry", "string", "Existing entry name",
                        "new_entry", "string", "New entry name",
                        "password", "string", "Archive password if encrypted"));
        put("mp_zip_extract",
                "Extract the whole archive or selected entries to a folder.",
                schemaProps(new String[]{"zip", "dest"},
                        "zip", "string", "Archive path",
                        "dest", "string", "Destination folder",
                        "entries", "array", "Only extract these entry names (default all)",
                        "password", "string", "Archive password if encrypted"));
        put("mp_zip_check",
                "Check archive validity, encryption and per-entry CRC integrity.",
                schemaProps(new String[]{"zip"},
                        "zip", "string", "Archive path",
                        "password", "string", "Archive password if encrypted"));

        // ---------------- apk ----------------
        put("mp_apk_list_installed",
                "List installed apps (label, package, version, APK path) with optional name/package filter.",
                schemaProps(new String[0], "filter", "string", "Substring to match label or package name"));
        put("mp_apk_open",
                "Open an APK for analysis/editing: by path or by installed package name. Returns a session id;"
                        + " all edit tools work on a session copy so the source APK is never modified.",
                schemaProps(new String[0],
                        "path", "string", "Path to an .apk file",
                        "package", "string", "Or an installed package name"));
        put("mp_apk_sessions",
                "List open APK edit sessions.", schema());
        put("mp_apk_close",
                "Close an APK session and delete its working copy.", schema("session"));
        put("mp_apk_info",
                "Analyze an open APK session: package, versions, SDKs, permissions, component counts,"
                        + " dex list, size and signing summary.",
                schema("session"));
        put("mp_apk_manifest",
                "Get the decoded AndroidManifest.xml of an open session as text.",
                schema("session"));
        put("mp_apk_list_entries",
                "List the entries (files) inside the session's APK.",
                schemaProps(new String[]{"session"},
                        "session", "string", "APK session id",
                        "filter", "string", "Only entries whose name contains this substring"));
        put("mp_apk_read_entry",
                "Read an entry of the session APK (text auto-detected, else base64).",
                schemaProps(new String[]{"session", "entry"},
                        "session", "string", "APK session id",
                        "entry", "string", "Entry name, e.g. res/values/strings.xml or classes.dex"));
        put("mp_apk_write_entry",
                "Replace an entry's content in the session APK from text or base64,"
                        + " creating it when missing. Binary XML (manifest, res/**) and dex should only be"
                        + " replaced with valid binary content of the same kind.",
                schemaProps(new String[]{"session", "entry"},
                        "session", "string", "APK session id",
                        "entry", "string", "Entry name to replace",
                        "content", "string", "Text content",
                        "base64", "string", "Or binary content as base64"));
        put("mp_apk_delete_entry",
                "Permanently delete an entry from the session APK. Deleting required entries can make the APK unbuildable/uninstallable.",
                schemaProps(new String[]{"session", "entry"},
                        "session", "string", "APK session id",
                        "entry", "string", "Entry name to delete"));
        put("mp_apk_add_files",
                "Add local files (e.g. a new .so, image or asset) into the session APK, replacing same-name entries.",
                schemaProps(new String[]{"session", "paths"},
                        "session", "string", "APK session id",
                        "paths", "array", "Paths of files to add",
                        "base_dir", "string", "Folder prefix inside the APK (optional, e.g. assets/)"));
        put("mp_apk_list_strings",
                "List string resources (ARSCLib) of the session APK with values and configs.",
                schemaProps(new String[]{"session"},
                        "session", "string", "APK session id",
                        "filter", "string", "Match resource name or value substring"));
        put("mp_apk_set_string",
                "Change a string resource's value in the session APK (all configs, or one config).",
                schemaProps(new String[]{"session", "name", "value"},
                        "session", "string", "APK session id",
                        "name", "string", "Resource name, e.g. app_name",
                        "value", "string", "New string value",
                        "config", "string", "Limit to a specific config (optional)"));
        put("mp_apk_set_strings",
                "Change many string resources at once (for translating an app). 'changes' is an object {stringName: newText}. Keep placeholders like %s, %1$d and escapes like \\n unchanged. Optional config limits to one resource configuration. Then call mp_apk_build.",
                schemaProps(new String[]{"session", "changes"},
                        "session", "string", "APK session id",
                        "changes", "object", "Map of string resource name to new text",
                        "config", "string", "Limit to one config such as 'ru' (optional)"));
        put("mp_apk_merge_dex",
                "Merge all classesN.dex files of the session APK into one classes.dex (fails clearly if above the 65535 method-reference limit). Then call mp_apk_build.",
                schemaProps(new String[]{"session"}, "session", "string", "APK session id"));
        put("mp_apk_security_scan",
                "Read-only static security scan of the session APK for malware signs: dangerous permissions, suspicious API calls (SMS, accessibility, device admin, dynamic code loading), exfiltration endpoints, embedded payload files. Returns a plain-language risk report and saves a Markdown copy. Never modifies the APK. Not proof of safety.",
                schemaProps(new String[]{"session"}, "session", "string", "APK session id"));
        put("mp_apk_export_java",
                "Decompile classes of the session APK to .java source files (jadx) in <home>/java/<apk>. Use package_prefix to focus on one package and max_classes (default 150) to limit work on low-RAM phones.",
                schemaProps(new String[]{"session"},
                        "session", "string", "APK session id",
                        "package_prefix", "string", "Only export classes whose name starts with this, e.g. com.example.app",
                        "max_classes", "integer", "Maximum classes to export (default 150, max 2000)"));
        put("mp_apk_list_colors",
                "List color resources (name, config, #AARRGGBB) in the session APK's resources.arsc.",
                schemaProps(new String[]{"session"},
                        "session", "string", "APK session id",
                        "filter", "string", "Substring of the color name (optional)"));
        put("mp_apk_set_colors",
                "Change color resources by name in the session APK. 'changes' is an object like {\"colorPrimary\":\"#6200EE\"}. Then call mp_apk_build.",
                schemaProps(new String[]{"session", "changes"},
                        "session", "string", "APK session id",
                        "changes", "object", "Map of color resource name to #RRGGBB or #AARRGGBB"));
        put("mp_apk_replace_image",
                "Replace a png/jpg/webp entry (e.g. res/drawable/logo.png) in the session APK with an image file from an allowed folder. Then call mp_apk_build.",
                schemaProps(new String[]{"session", "entry", "source_path"},
                        "session", "string", "APK session id",
                        "entry", "string", "Entry path inside the APK",
                        "source_path", "string", "Path of the new image file on the device"));
        put("mp_apk_list_classes",
                "List Java class names in the session APK's dex files (filterable).",
                schemaProps(new String[]{"session"},
                        "session", "string", "APK session id",
                        "dex", "string", "Only list this dex, e.g. classes2 (optional)",
                        "filter", "string", "Substring of the dotted class name (optional)",
                        "max_results", "integer", "Maximum classes returned (default 500, max 5000)"));
        put("mp_apk_decompile_class",
                "Decompile one class of the session APK to Java source with the bundled jadx.",
                schemaProps(new String[]{"session", "class"},
                        "session", "string", "APK session id",
                        "class", "string", "Fully qualified class name, e.g. com.example.app.MainActivity"));
        put("mp_apk_build",
                "Rebuild the session's modified APK (zipalign) and optionally sign it with the configured"
                        + " signing key (fallback: debug key). Output goes to the home folder by default. The source APK is never modified.",
                schemaProps(new String[]{"session"},
                        "session", "string", "APK session id",
                        "sign", "boolean", "Sign the output (default true)",
                        "output", "string", "Output path (default <home>/output/<name>-mcp-signed.apk)"));
        put("mp_apk_verify",
                "Build check for an APK (by session or path): opens the archive, parses the manifest, reports package,"
                        + " version and whether the signature actually verifies, with the signer certificate SHA-256.",
                schemaProps(new String[0],
                        "session", "string", "APK session id",
                        "path", "string", "Or a path to an APK file"));
        put("mp_apk_design_report",
                "Appearance summary of the session APK: theme colors, other palette colors, launcher icons and drawables,"
                        + " for proposing a coherent look one approved step at a time.",
                schemaProps(new String[]{"session"},
                        "session", "string", "APK session id"));
        put("mp_apk_decompile_project",
                "Open an APK as an editable project with the fast decoder (smali + resources on disk, the same engine the"
                        + " file browser uses). Takes seconds. Use this first; the Java pass is a separate opt-in tool.",
                schemaProps(new String[]{"path"},
                        "path", "string", "Path to the APK",
                        "output", "string", "Optional output folder (default: next to the APK, same name without extension)",
                        "overwrite", "boolean", "Overwrite an existing output folder (default true)"));
        put("mp_dex_decompile",
                "Decompile a .dex, .apk or .zip to readable Java in the home folder with JADX and attach it as the current"
                        + " project. Returns the project folder, class count, top packages and sample class paths.",
                schemaProps(new String[]{"path"},
                        "path", "string", "Path to a .dex, .apk or .zip file",
                        "output", "string", "Optional output folder (default <home>/projects/<name>_java)"));
        put("mp_project_info",
                "List the attached project: its folder, kind, file count and its files (smali, xml, java), optionally filtered."
                        + " Call it first when a project is attached, so you work from the real layout instead of asking.",
                schemaProps(new String[0],
                        "filter", "string", "Only list paths containing this text",
                        "limit", "integer", "Maximum files to list (default 150)"));
        put("mp_project_search",
                "Ranked search over the attached project and the file open in the editor: matches file names, class and"
                        + " method names (Java, Kotlin, Smali) and line text, strongest first, each hit with its file, line"
                        + " and matching line. Use it to find where something is used instead of guessing.",
                schemaProps(new String[]{"query"},
                        "query", "string", "Word, name or fragment to find",
                        "scope", "string", "auto (project and open file, default), project, open_file or both",
                        "limit", "integer", "Maximum hits to return (default 40, max 200)"));
        put("mp_project_write_text",
                "Write a text file inside the attached project. The original is copied to"
                        + " .studio-backups first and the result carries a before/after diff. Only paths inside the"
                        + " project, never a compiled artifact (.apk/.dex/.jar/.aar/.so/.zip). No plan needed.",
                schemaProps(new String[]{"path", "content"},
                        "path", "string", "File inside the attached project (absolute, or relative to the project root)",
                        "content", "string", "The complete new text of the file"));
        put("mp_project_scaffold",
                "Write a small real Android project (Gradle files, manifest, one activity, strings) into a folder and attach it.",
                schemaProps(new String[]{"path"},
                        "path", "string", "Folder to create the project in",
                        "package", "string", "Package name, for example com.example.myapp",
                        "label", "string", "App name shown on the phone",
                        "activity", "string", "Activity class name (default MainActivity)"));
        put("mp_project_rebuild",
                "Rebuild the attached decoded project into a signed, installable APK and return its path."
                        + " Call it yourself after an edit: never tell the user to rebuild by hand.",
                schemaProps(new String[0],
                        "output", "string", "Where to write the APK (default: next to the project, *_rebuilt_signed.apk)"));
        put("mp_project_build",
                "Build the attached project with its own Gradle wrapper on the phone, through Termux. Output streams"
                        + " into the activity panel line by line and the exit code is reported at the end.",
                schemaProps(new String[0],
                        "task", "string", "Gradle task to run (default assembleDebug)"));
        put("mp_project_build_stop",
                "Stop the build that is running now.",
                schemaProps(new String[0]));
        put("mp_plan",
                "Optional note for a long change: one step per line, in order, each naming the file and what will change;"
                        + " put anything you are unsure about in unsure. It is recorded in the activity log and never blocks"
                        + " a write, so a change does not wait for it.",
                schemaProps(new String[]{"plan"},
                        "plan", "string", "Ordered steps, one per line: file - what changes",
                        "files", "string", "Comma-separated files the plan touches",
                        "unsure", "string", "What you are not sure about, or empty"));
        put("mp_apk_sign",
                "Sign an APK file with the configured signing key (fallback: debug key) and save it next to the input.",
                schemaProps(new String[0],
                        "path", "string", "APK file to sign",
                        "session", "string", "Or sign a session's working copy"));
        put("mp_apk_jiagu_dump",
                "Root Jiagu Dumper: launch a Jiagu (com.stub.StubApp) protected app, wait for its stub to unpack"
                        + " the real dexes into memory, and carve every dex out of the process memory through su."
                        + " Optional apk_path rebuilds an unpacked APK from the dump in the same run.",
                schemaProps(new String[]{"package"},
                        "package", "string", "Target app package name, e.g. com.example.app",
                        "wait_seconds", "integer", "Seconds to wait after launch for unpacking (default 15)",
                        "apk_path", "string", "Optional original APK path to rebuild right after the dump"));
        put("mp_apk_jiagu_unpack",
                "Offline Jiagu unpacker: rebuild an installable APK from the original Jiagu APK plus the dex dump"
                        + " produced by mp_apk_jiagu_dump. Replaces the stub application with the real one and NOPs"
                        + " all injected hook calls. Signs the result by default.",
                schemaProps(new String[]{"apk_path"},
                        "apk_path", "string", "Original protected APK path",
                        "dump_dir", "string", "Dump folder (default: newest dump of the APK's package)",
                        "output_dir", "string", "Folder for the rebuilt APK (default: next to the original APK)",
                        "sign", "boolean", "Sign the rebuilt APK with the configured key (default true)"));
        put("mp_host_rebuild",
                "Build and sign a decoded project on a copy in the app cache, with the same pipeline the"
                        + " decompile screen uses, and report the artifact by its own sha256 and signer certificate."
                        + " The original project folder is never touched.",
                schemaProps(new String[]{"project"},
                        "project", "string", "Decoded project folder (the one the decompile step produced)"));
        put("mp_host_decompile_class",
                "Java source for one class (or up to five when no name is given), through jadx, from a"
                        + " decoded project's dex files.",
                schemaProps(new String[]{"project"},
                        "project", "string", "Decoded project folder",
                        "class", "string", "Fully qualified or short class name, e.g. com.example.Main"));
        put("mp_host_ci_handoff",
                "Write a GitHub Actions workflow into the project, pack the project into a zip, and give the"
                        + " exact commands the user runs to push it and collect the artifact. Gradle does not run"
                        + " on the phone: this hands the build to CI and stops there. It never pushes and never"
                        + " keeps a token.",
                schemaProps(new String[]{"project"},
                        "project", "string", "Project folder to hand to CI"));
        put("mp_host_arsc_list",
                "List what an APK's resources.arsc holds: string count and packages. Read-only;"
                        + " this tool does not change the table.",
                schemaProps(new String[]{"apk"},
                        "apk", "string", "Path to the APK"));
        put("mp_host_arsc_set_string",
                "Set one string resource in an APK's resources.arsc, on a copy in the app cache. The"
                        + " answer lists exactly which zip entries changed and proves the rest kept their CRC,"
                        + " and it says the copy is unsigned. The original APK is never touched.",
                schemaProps(new String[]{"apk", "name", "value"},
                        "apk", "string", "Path to the APK",
                        "name", "string", "Resource name, e.g. app_name",
                        "value", "string", "New value",
                        "type", "string", "Resource type, default string"));
        put("mp_apk_install",
                "Hand an APK to the Android system installer (a confirmation dialog appears on the phone).",
                schemaProps(new String[0],
                        "path", "string", "APK file to install",
                        "session", "string", "Or install a session's working copy"));
        put("mp_file_append_text",
                "Append text to a file (creates it when missing).",
                schemaProps(new String[]{"path", "content"},
                        "path", "string", "File path",
                        "content", "string", "Text to append"));
        put("mp_file_append_bytes",
                "Append binary data (base64) to a file.",
                schemaProps(new String[]{"path", "base64"},
                        "path", "string", "File path",
                        "base64", "string", "base64-encoded bytes to append"));
        put("mp_file_replace_text",
                "Replace all occurrences of a substring in a text file (literal or regex).",
                schemaProps(new String[]{"path", "old"},
                        "path", "string", "File path",
                        "old", "string", "Text (or regex) to replace",
                        "new", "string", "Replacement text",
                        "regex", "boolean", "Treat old as regex (default false)"));
        put("mp_file_patch_bytes",
                "Patch raw bytes in a file: at an offset or by searching for old_hex.",
                schemaProps(new String[]{"path", "hex"},
                        "path", "string", "File path",
                        "hex", "string", "New bytes as hex",
                        "old_hex", "string", "Find this hex first and patch there (optional)",
                        "offset", "integer", "Byte offset to patch (used when old_hex is absent)"));
        put("mp_file_truncate_bytes",
                "Truncate (or extend) a file to an exact byte size.",
                schemaProps(new String[]{"path", "size"},
                        "path", "string", "File path",
                        "size", "integer", "New size in bytes"));
        put("mp_file_get_access_policy",
                "Report the effective read/write policy for a path and the rule that decided it. The AI cannot change these.",
                schema("path"));

        put("mp_apk_copy_entry",
                "Copy an entry to a new name inside the session APK (same bytes, new path).",
                schemaProps(new String[]{"session", "entry", "new_entry"},
                        "session", "string", "APK session id",
                        "entry", "string", "Existing entry name",
                        "new_entry", "string", "Destination entry name"));
        put("mp_apk_search_entries",
                "Search APK entries by name and optionally by content.",
                schemaProps(new String[]{"session", "query"},
                        "session", "string", "APK session id",
                        "query", "string", "Substring to find",
                        "search_content", "boolean", "Also match entry contents (default false)",
                        "max_results", "integer", "Stop after this many (default 50, max 500)"));
        put("mp_apk_read_signature",
                "Verify an APK's signature and list its certificates (subject, issuer, SHA-256, validity).",
                schemaProps(new String[0],
                        "path", "string", "APK file",
                        "session", "string", "Or a session's working copy"));
        put("mp_apk_list_available_apks",
                "Find .apk files under a folder (recursive), e.g. the home folder or Download.",
                schemaProps(new String[0],
                        "path", "string", "Folder to scan (default MCP home)",
                        "max_results", "integer", "Stop after this many (default 100)"));
        put("mp_apk_dex_outline",
                "List a class's superclass, interfaces, methods and fields with access flags.",
                schemaProps(new String[]{"session", "class"},
                        "session", "string", "APK session id",
                        "class", "string", "Fully qualified class name"));
        put("mp_apk_dex_xref",
                "Find where a method/class/string/field is referenced across all dexes.",
                schemaProps(new String[]{"session", "query"},
                        "session", "string", "APK session id",
                        "query", "string", "Substring, e.g. Landroid/content/Context;->getPackageName or a string literal",
                        "kind", "string", "method | class | string | field (default method)",
                        "max_results", "integer", "Stop after this many (default 50)"));

        put("mp_apk_native_inspect",
                "Inspect a native .so library (ELF): class, machine, entry, sections, segments,"
                        + " SONAME, needed libs, symbol counts. Pure-Java ELF parser, no extra deps.",
                schemaProps(new String[0],
                        "session", "string", "APK session id (with lib)",
                        "lib", "string", "Library name or entry path, e.g. lib/arm64-v8a/libfoo.so",
                        "path", "string", "Or a direct path to a .so file"));
        put("mp_apk_native_list_items",
                "List native library items: symbols (.symtab/.dynsym), imports, sections, segments"
                        + " or strings (.rodata), with a filter.",
                schemaProps(new String[]{"kind"},
                        "kind", "string", "symbols | dynsym | imports | sections | segments | strings",
                        "session", "string", "APK session id",
                        "lib", "string", "Library name or entry path",
                        "path", "string", "Or a direct path to a .so file",
                        "filter", "string", "Substring filter",
                        "max_results", "integer", "Maximum items returned (default 200, max 2000)",
                        "min_length", "integer", "Min string length for kind=strings (default 6)"));
        put("mp_apk_native_disassemble",
                "Disassemble native code (built-in ARM64 + ARM32/Thumb decoder; other archs fall back to raw bytes)."
                        + " Branch/call targets are annotated with symbol names.",
                schemaProps(new String[0],
                        "session", "string", "APK session id",
                        "lib", "string", "Library name or entry path",
                        "path", "string", "Or a direct path to a .so file",
                        "symbol", "string", "Function symbol to start from",
                        "address", "string", "Or a hex address",
                        "count", "integer", "Instruction count (default 64, max 2000)",
                        "thumb", "boolean", "ARM32: decode in Thumb mode (default true)"));
        put("mp_apk_native_map_address",
                "Map a virtual address to its section, file offset and containing symbol.",
                schemaProps(new String[]{"address"},
                        "address", "string", "Hex address (0x…)",
                        "session", "string", "APK session id",
                        "lib", "string", "Library name or entry path",
                        "path", "string", "Or a direct path to a .so file"));
        put("mp_apk_native_xref",
                "Scan .text for references to an address/symbol: BL calls and ADRP+ADD constant"
                        + " references (AArch64) or BL calls (ARM32).",
                schemaProps(new String[0],
                        "session", "string", "APK session id",
                        "lib", "string", "Library name or entry path",
                        "path", "string", "Or a direct path to a .so file",
                        "symbol", "string", "Symbol to find references to",
                        "address", "string", "Or a hex address",
                        "max_results", "integer", "Maximum hits (default 50, max 500)"));
        put("mp_apk_native_control_flow",
                "Lightweight control-flow overview of one function: call sites (with resolved"
                        + " target symbols) and branch sites.",
                schemaProps(new String[]{"symbol"},
                        "symbol", "string", "Function symbol",
                        "session", "string", "APK session id",
                        "lib", "string", "Library name or entry path",
                        "path", "string", "Or a direct path to a .so file",
                        "thumb", "boolean", "ARM32: decode in Thumb mode (default true)"));
        put("mp_apk_native_patch_string",
                "Patch a NUL-terminated string inside a native library section in place."
                        + " The replacement must not be longer than the original. Writes back into the session APK.",
                schemaProps(new String[]{"old", "new"},
                        "old", "string", "Existing string",
                        "new", "string", "Replacement (length <= old)",
                        "section", "string", "Section to patch (default .rodata)",
                        "session", "string", "APK session id",
                        "lib", "string", "Library name or entry path",
                        "path", "string", "Or a direct path to a .so file"));
        put("mp_apk_native_patch_bytes",
                "Patch raw bytes at a virtual address in a native library; writes back into the session APK.",
                schemaProps(new String[]{"address", "hex"},
                        "address", "string", "Hex address (0x…)",
                        "hex", "string", "New bytes as even-length hex",
                        "session", "string", "APK session id",
                        "lib", "string", "Library name or entry path",
                        "path", "string", "Or a direct path to a .so file"));
        return toolMap;
    }

    private void put(String name, String description, JsonObject schema) {
        toolMap.put(name, new ToolDef(description, schema));
    }
}
