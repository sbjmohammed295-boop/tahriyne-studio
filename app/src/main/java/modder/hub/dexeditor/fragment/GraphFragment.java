/*
 * Dex-Editor-Android an Advanced Dex Editor for Android
 * Copyright 2024-26, developer-krushna
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 *     * Redistributions of source code must retain the above copyright
 * notice, this list of conditions and the following disclaimer.
 *     * Redistributions in binary form must reproduce the above
 * copyright notice, this list of conditions and the following disclaimer
 * in the documentation and/or other materials provided with the
 * distribution.
 *     * Neither the name of developer-krushna nor the names of its
 * contributors may be used to endorse or promote products derived from
 * this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
 * LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
 * A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
 * OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
 * LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
 * DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
 * THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package modder.hub.dexeditor.fragment;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import android.util.Base64;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.PopupMenu;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import io.github.abdurazaaqmohammed.MPManager.R;
import io.github.abdurazaaqmohammed.util.io.CopyUtil;
import modder.hub.dexeditor.activity.DexEditorActivity;

/*
Author @developer-krushna
Viz.js 3.14.0
Copyright (c) 2023 Michael Daines

This distribution contains other software in object code form:
Graphviz https://www.graphviz.org
Expat https://libexpat.github.io
*/

/**
 * The method flow chart plus its written explanation.
 *
 * <p>Both halves are produced by the same parse of the same smali
 * ({@link modder.hub.dexeditor.GraphDot.SmaliFlowChart}), so the picture and
 * the sentences can never drift apart. The explanation is local text: it reads
 * the same with no AI configured and no network. The AI button is an extra, not
 * the way the explanation is produced.
 */
public class GraphFragment extends Fragment {

    private String className;
    private String title;
    private String subtitle;
    private String dotContent;
    private String explanation;

    private boolean explaining;

    public io.github.abdurazaaqmohammed.agent.AssistantContext assistantContext() {
        String method = title;
        if (title != null && subtitle != null) {
            int start = title.lastIndexOf('.');
            method = title.substring(start + 1) + subtitle;
        }
        return new io.github.abdurazaaqmohammed.agent.AssistantContext(className + ".smali", className,
                method, 0, 0, 0).withScreen(getString(explaining
                ? R.string.studio_assistant_explanation : R.string.flowchart));
    }

    public static GraphFragment newInstance(String className, String title, String subtitle, String dot) {
        return newInstance(className, title, subtitle, dot, null);
    }

    public static GraphFragment newInstance(String className, String title, String subtitle,
                                            String dot, String explanation) {
        GraphFragment fragment = new GraphFragment();
        Bundle args = new Bundle();
        args.putString("className", className);
        args.putString("title", title);
        args.putString("subtitle", subtitle);
        args.putString("dot", dot);
        args.putString("explain", explanation);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            className = getArguments().getString("className");
            title = getArguments().getString("title");
            subtitle = getArguments().getString("subtitle");
            dotContent = getArguments().getString("dot");
            explanation = getArguments().getString("explain");
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_graph_view, container, false);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        View menuBtn = view.findViewById(R.id.linear_left);

        if (getActivity() instanceof DexEditorActivity activity) {
            activity.setToolbarTitle(className.replace("/", "."));
            activity.setToolbarSubtitle(subtitle);
        }

        menuBtn.setOnClickListener(v -> {
            if (GraphFragment.this.getActivity() instanceof DexEditorActivity) {
                ((DexEditorActivity) GraphFragment.this.getActivity()).toggleDrawer();
            }
        });

        menuBtn.setOnLongClickListener(new View.OnLongClickListener() {
            private boolean onMenuItemClick(MenuItem menuItem) {
                int id = menuItem.getItemId();
                if (id == 5) { // Locate
                    if (GraphFragment.this.getActivity() instanceof DexEditorActivity) {
                        ((DexEditorActivity) GraphFragment.this.getActivity()).locateClass(className);
                    }
                } else {
                    Activity context = GraphFragment.this.requireActivity();
                    CopyUtil.copyToClipboard(context, menuItem.getTitle().toString());
                }
                return true;
            }

            @Override
            public boolean onLongClick(View v) {
                PopupMenu popupMenu = new PopupMenu(GraphFragment.this.requireContext(), v);
                Menu menu = popupMenu.getMenu();
                menu.add(1, 1, 1, title);
                menu.add(2, 2, 2, className.replace('/', '.'));
                menu.add(3, 3, 3, className);
                menu.add(4, 4, 4, "L" + className + ";");
                menu.add(5, 5, 5, "Locate");

                popupMenu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
                    @Override
                    public boolean onMenuItemClick(MenuItem menuItem) {
                        return onMenuItemClick(menuItem);
                    }
                });

                popupMenu.show();
                return true;
            }
        });

        WebView webView = view.findViewById(R.id.webView);
        WebSettings webSettings = webView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setSupportZoom(true);
        webSettings.setBuiltInZoomControls(true);
        webSettings.setDisplayZoomControls(false);
        webSettings.setUseWideViewPort(true);
        // The chart opens at its real size so the text is readable, and the
        // page's own control switches it to fit-width. Overview mode would
        // shrink the whole page to the screen and undo that.
        webSettings.setLoadWithOverviewMode(false);
        webSettings.setDomStorageEnabled(false);
        webSettings.setAllowFileAccess(false);
        webSettings.setAllowContentAccess(false);
        webSettings.setBlockNetworkLoads(true);

        String base64Dot = Base64.encodeToString(
                (dotContent == null ? "digraph{}" : dotContent).getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
        String base64Explain = Base64.encodeToString(
                (explanation == null ? "" : explanation).getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);

        boolean dark = true;
        if (getActivity() instanceof DexEditorActivity dexActivity) {
            dark = !dexActivity.isLightTheme();
        } else {
            dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
        }
        boolean rtl = "ar".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
        boolean hasExplain = explanation != null && !explanation.isEmpty();

        String html = buildPage(dark, rtl, hasExplain, base64Dot, base64Explain);

        webView.setBackgroundColor(dark ? 0xFF0B1220 : 0xFFF7F7FA);
        // Serve only the generated page and the bundled script from an in-memory
        // origin. No local file access, remote requests, or shared cache file.
        byte[] page = html.getBytes(StandardCharsets.UTF_8);
        String origin = "https://studio-chart.invalid";
        webView.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public void onReceivedTitle(WebView view, String title) {
                explaining = "studio-explanation".equals(title);
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if ((origin + "/chart").equals(url)) {
                    return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(page));
                }
                if ((origin + "/viz-standalone.js").equals(url)) {
                    try {
                        return new WebResourceResponse("application/javascript", "UTF-8",
                                view.getContext().getAssets().open("viz-standalone.js"));
                    } catch (IOException ignored) { }
                }
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                        java.util.Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
            }
        });
        webView.loadUrl(origin + "/chart");
    }

    public static String buildPage(boolean dark, boolean rtl, boolean hasExplain,
                        String base64Dot, String base64Explain) {
        String bg = dark ? "#0B1220" : "#F7F7FA";
        String card = dark ? "#131A29" : "#FFFFFF";
        String hair = dark ? "#242C3D" : "#E2E4EC";
        String text = dark ? "#E9ECF4" : "#15181F";
        String muted = dark ? "#A9AFC4" : "#5B6273";
        String codeBg = dark ? "#0F1522" : "#F1F2F6";
        String accent = "#8B7CFF";
        String teal = "#38E1C6";

        // Chart first in the markup, so in a right-to-left page it is the
        // rightmost tab and the one the screen opens on. The second tab sits to
        // its left, which is where a second tab belongs in RTL.
        String segment = hasExplain
                ? "<div class=\"seg\" dir=\"" + (rtl ? "rtl" : "ltr") + "\">"
                + "<button id=\"tabGraph\" class=\"on\" onclick=\"showTab('graph')\">"
                + (rtl ? "المخطط" : "Chart") + "</button>"
                + "<button id=\"tabExplain\" onclick=\"showTab('explain')\">"
                + (rtl ? "الشرح" : "Explanation") + "</button>"
                + "</div>"
                : "";

        String zoom = "<div class=\"zoom\" dir=\"" + (rtl ? "rtl" : "ltr") + "\" id=\"zoom\" style=\"display:none\">"
                + "<button id=\"zActual\" class=\"on\" onclick=\"setZoom(false)\">"
                + (rtl ? "الحجم الحقيقي" : "Actual size") + "</button>"
                + "<button id=\"zFit\" onclick=\"setZoom(true)\">"
                + (rtl ? "ملاءمة العرض" : "Fit width") + "</button>"
                + "<span class=\"zhint\">" + (rtl ? "اسحب للتحرّك، اقرص للتكبير" : "drag to pan, pinch to zoom")
                + "</span>"
                + "</div>";

        String graphCss = dark
                ? "        svg { background: transparent; }\n"
                + "        svg > g > polygon { fill: " + bg + "; }\n"
                + "        svg text { fill: " + text + "; }\n"
                + "        svg g.node polygon, svg g.node rect { fill: #161C2B; stroke: #3A3F52; }\n"
                + "        svg g.node path { stroke: #3A3F52; }\n"
                + "        svg g.cluster polygon { fill: #10182A; stroke: #2A3145; }\n"
                : "";

        return "<!DOCTYPE html>\n"
                + "<html dir=\"" + (rtl ? "rtl" : "ltr") + "\">\n"
                + "<head>\n"
                + "    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, user-scalable=yes\">\n"
                + "    <style>\n"
                + "        :root { color-scheme: " + (dark ? "dark" : "light") + "; }\n"
                + "        * { box-sizing: border-box; }\n"
                + "        body { margin: 0; padding: 12px; background: " + bg + "; color: " + text + ";\n"
                + "               font-family: -apple-system, 'Roboto', 'Noto Sans Arabic', sans-serif;\n"
                + "               font-size: 14px; line-height: 1.55; }\n"
                // Any Latin or smali run keeps its own direction, so a neutral
                // character at its edge (the ';' of a type descriptor, the ':'
                // of a label) stays where it belongs.
                + "        .ltr { unicode-bidi: isolate; direction: ltr; }\n"
                + "        .seg { display: flex; gap: 8px; margin: 0 0 12px; }\n"
                + "        .seg button { flex: 1; padding: 9px 12px; border-radius: 10px;\n"
                + "               border: 1px solid " + hair + "; background: " + card + "; color: " + muted + ";\n"
                + "               font-size: 14px; font-weight: 600; font-family: inherit; }\n"
                + "        .seg button.on { border-color: " + accent + "; color: " + text + ";\n"
                + "               background: " + (dark ? "#1B1F35" : "#EEEBFF") + "; }\n"
                + "        .zoom { display: flex; align-items: center; gap: 8px; margin: 0 0 10px;\n"
                + "               flex-wrap: wrap; }\n"
                + "        .zoom button { border: 1px solid " + hair + "; background: " + card + ";\n"
                + "               color: " + muted + "; border-radius: 999px; padding: 5px 12px;\n"
                + "               font-size: 12px; font-weight: 600; font-family: inherit; }\n"
                + "        .zoom button.on { border-color: " + accent + "; color: " + text + ";\n"
                + "               background: " + (dark ? "#1B1F35" : "#EEEBFF") + "; }\n"
                + "        .zhint { font-size: 11px; color: " + muted + "; }\n"
                + "        #graph { overflow: auto; text-align: center; width: 100%; }\n"
                + "        #graph svg { display: block; margin: 0 auto; }\n"
                + graphCss
                + "        .error { color: #FF6B6B; font-family: monospace; padding: 16px;\n"
                + "               text-align: start; background: " + card + "; border: 1px solid " + hair + ";\n"
                + "               border-radius: 14px; }\n"
                + "        .explain { background: " + card + "; border: 1px solid " + hair + ";\n"
                + "               border-radius: 16px; padding: 14px 14px 6px; }\n"
                + "        .explain h2 { font-size: 17px; margin: 0 0 6px; }\n"
                + "        .explain h3 { font-size: 14px; margin: 18px 0 8px; color: " + muted + ";\n"
                + "               text-transform: none; letter-spacing: 0; }\n"
                + "        .sig { font-family: monospace; font-size: 12px; color: " + accent + ";\n"
                + "               background: " + codeBg + "; padding: 8px 10px; border-radius: 10px;\n"
                + "               overflow-x: auto; white-space: pre-wrap; word-break: break-all;\n"
                + "               unicode-bidi: isolate; direction: ltr; text-align: left; }\n"
                + "        .facts { display: flex; flex-wrap: wrap; gap: 6px; margin: 10px 0; }\n"
                + "        .fact { font-size: 12px; color: " + muted + "; background: " + codeBg + ";\n"
                + "               border: 1px solid " + hair + "; border-radius: 999px; padding: 4px 10px; }\n"
                + "        .fact b { color: " + text + "; font-weight: 600; }\n"
                + "        .lead { color: " + text + "; margin: 10px 0 4px; }\n"
                + "        ol.blocks { padding-inline-start: 0; list-style: none; margin: 0; }\n"
                + "        ol.blocks > li { border-top: 1px solid " + hair + "; padding: 12px 0 6px; }\n"
                + "        .bhead { display: flex; flex-wrap: wrap; gap: 8px; align-items: baseline; }\n"
                + "        .bid { font-weight: 700; color: " + accent + "; }\n"
                + "        .brange { font-size: 12px; color: " + muted + "; }\n"
                + "        .bwhat { margin: 6px 0; font-size: 13px; }\n"
                + "        ul.ins { margin: 6px 0 4px; padding-inline-start: 0; list-style: none; }\n"
                + "        ul.ins li { margin: 8px 0; padding-inline-start: 10px;\n"
                + "               border-inline-start: 1px solid " + hair + "; }\n"
                + "        ul.ins code { font-size: 11px; color: " + teal + "; background: " + codeBg + ";\n"
                + "               unicode-bidi: isolate; direction: ltr; display: inline-block;\n"
                + "               padding: 1px 5px; border-radius: 6px; word-break: break-all;\n"
                + "               white-space: pre; text-align: left; }\n"
                + "        .why { font-size: 13px; color: " + text + "; }\n"
                + "        .next { font-size: 12px; color: " + muted + "; margin: 6px 0 0;\n"
                + "               border-inline-start: 2px solid " + accent + "; padding-inline-start: 8px; }\n"
                + "        details.impactbox { margin-top: 10px; border: 1px solid " + hair + ";\n"
                + "               border-radius: 12px; padding: 8px 10px; background: " + codeBg + "; }\n"
                + "        details.impactbox summary { cursor: pointer; font-size: 13px; font-weight: 600;\n"
                + "               color: " + accent + "; }\n"
                + "        .impact h4 { font-size: 13px; margin: 8px 0 4px; }\n"
                + "        .impact ul { margin: 4px 0 8px; padding-inline-start: 16px; }\n"
                + "        .impact li { font-size: 12px; margin: 2px 0; }\n"
                + "        .scope { font-size: 12px; color: " + muted + "; margin: 8px 0 2px; }\n"
                + "        .scope.real::before { content: '\\2713  '; color: " + teal + "; }\n"
                + "        .scope.estimate::before { content: '\\2248  '; color: #FFB86B; }\n"
                + "        ul { padding-inline-start: 18px; }\n"
                + "    </style>\n"
                + "</head>\n"
                + "<body>\n"
                + segment
                + zoom
                + "    <div id=\"graph\">" + (rtl ? "جارٍ رسم المخطط…" : "Rendering chart…") + "</div>\n"
                + (hasExplain ? "    <div id=\"explain\" style=\"display:none\"></div>\n" : "")
                + "    <div id=\"layoutcheck\" data-violations=\"-1\" style=\"display:none\"></div>\n"
                + "    <script src=\"./viz-standalone.js\"></script>\n"
                + "    <script>\n"
                + "        var base64Dot = '" + base64Dot + "';\n"
                + "        var base64Explain = '" + base64Explain + "';\n"
                + "        var bgColor = '" + bg + "';\n"
                + "        var SVGNS = 'http://www.w3.org/2000/svg';\n"
                + "        var natW = 0, natH = 0, fitMode = false;\n"
                + "        function decode(b64) {\n"
                + "            return decodeURIComponent(escape(window.atob(b64)));\n"
                + "        }\n"
                + "        function showTab(which) {\n"
                + "            var g = document.getElementById('graph');\n"
                + "            var e = document.getElementById('explain');\n"
                + "            var bg = document.getElementById('tabGraph');\n"
                + "            var be = document.getElementById('tabExplain');\n"
                + "            if (!e || !bg || !be) return;\n"
                + "            var graph = which === 'graph';\n"
                + "            g.style.display = graph ? 'block' : 'none';\n"
                + "            e.style.display = graph ? 'none' : 'block';\n"
                + "            document.getElementById('zoom').style.display = graph && natW ? 'flex' : 'none';\n"
                + "            bg.className = graph ? 'on' : '';\n"
                + "            be.className = graph ? '' : 'on';\n"
                + "            document.title = graph ? 'studio-chart' : 'studio-explanation';\n"
                + "            if (graph) applyZoom();\n"
                + "        }\n"
                + "        function setZoom(fit) {\n"
                + "            fitMode = !!fit;\n"
                + "            var a = document.getElementById('zActual'), f = document.getElementById('zFit');\n"
                + "            if (a) a.className = fitMode ? '' : 'on';\n"
                + "            if (f) f.className = fitMode ? 'on' : '';\n"
                + "            applyZoom();\n"
                + "        }\n"
                + "        function applyZoom() {\n"
                + "            var host = document.getElementById('graph');\n"
                + "            var svg = host ? host.querySelector('svg') : null;\n"
                + "            if (!svg || !natW) return;\n"
                + "            // The viewport, not the container: a wide chart widens the\n"
                + "            // container it sits in, and measuring that would scale the chart\n"
                + "            // to a width the screen does not have.\n"
                + "            var vw = window.innerWidth || document.documentElement.clientWidth || 400;\n"
                + "            var avail = Math.max(120, vw - 24);\n"
                + "            if (fitMode && natW > avail) {\n"
                + "                svg.style.width = avail + 'px';\n"
                + "            } else {\n"
                + "                svg.style.width = natW + 'px';\n"
                + "            }\n"
                + "            svg.style.height = 'auto';\n"
                + "        }\n"
                + "        function union(a, b) {\n"
                + "            var x = Math.min(a.x, b.x), y = Math.min(a.y, b.y);\n"
                + "            return { x: x, y: y,\n"
                + "                     width: Math.max(a.x + a.width, b.x + b.width) - x,\n"
                + "                     height: Math.max(a.y + a.height, b.y + b.height) - y };\n"
                + "        }\n"
                + "        function shiftText(t, dx) {\n"
                + "            var spans = t.querySelectorAll('tspan'), moved = false, i;\n"
                + "            for (i = 0; i < spans.length; i++) {\n"
                + "                var x = parseFloat(spans[i].getAttribute('x'));\n"
                + "                if (!isNaN(x)) { spans[i].setAttribute('x', x + dx); moved = true; }\n"
                + "            }\n"
                + "            if (!moved) {\n"
                + "                var tx = parseFloat(t.getAttribute('x'));\n"
                + "                if (!isNaN(tx)) t.setAttribute('x', tx + dx);\n"
                + "            }\n"
                + "        }\n"
                + "        // Graphviz sizes a node from its own font metrics. The glyphs are\n"
                + "        // drawn by this engine, whose font may be wider, so a label can\n"
                + "        // still stick out of the box Graphviz drew for it. Measure the\n"
                + "        // real text, grow the box to hold it, and swap the plain polygon\n"
                + "        // for a rounded rect of the size the text actually needs.\n"
                + "        function fixNodes(svg) {\n"
                + "            var bad = 0;\n"
                + "            var nodes = svg.querySelectorAll('g.node');\n"
                + "            for (var n = 0; n < nodes.length; n++) {\n"
                + "                var node = nodes[n];\n"
                + "                var poly = node.querySelector('polygon');\n"
                + "                var texts = node.querySelectorAll('text');\n"
                + "                if (!poly || !texts.length) continue;\n"
                + "                var tb = null;\n"
                + "                for (var t = 0; t < texts.length; t++) {\n"
                + "                    var b = texts[t].getBBox();\n"
                + "                    if (!b || !b.width) continue;\n"
                + "                    tb = tb ? union(tb, b) : b;\n"
                + "                }\n"
                + "                if (!tb) continue;\n"
                + "                var pb = poly.getBBox();\n"
                + "                var padX = 14, padY = 9;\n"
                + "                var needW = Math.max(pb.width, tb.width + padX * 2);\n"
                + "                var needH = Math.max(pb.height, tb.height + padY * 2);\n"
                + "                var cx = pb.x + pb.width / 2, cy = pb.y + pb.height / 2;\n"
                + "                var nx = cx - needW / 2, ny = cy - needH / 2;\n"
                + "                var rect = document.createElementNS(SVGNS, 'rect');\n"
                + "                rect.setAttribute('x', nx);\n"
                + "                rect.setAttribute('y', ny);\n"
                + "                rect.setAttribute('width', needW);\n"
                + "                rect.setAttribute('height', needH);\n"
                + "                rect.setAttribute('rx', 10);\n"
                + "                rect.setAttribute('ry', 10);\n"
                + "                rect.setAttribute('fill', poly.getAttribute('fill') || '#161C2B');\n"
                + "                rect.setAttribute('stroke', poly.getAttribute('stroke') || '#3A3F52');\n"
                + "                rect.setAttribute('stroke-width', poly.getAttribute('stroke-width') || '1');\n"
                + "                node.replaceChild(rect, poly);\n"
                + "                var dx = (nx + padX) - tb.x;\n"
                + "                if (Math.abs(dx) > 0.5) {\n"
                + "                    for (var s = 0; s < texts.length; s++) shiftText(texts[s], dx);\n"
                + "                }\n"
                + "                // The check the render has to pass: no text outside its box.\n"
                + "                for (var c = 0; c < texts.length; c++) {\n"
                + "                    var cb = texts[c].getBBox();\n"
                + "                    if (!cb || !cb.width) continue;\n"
                + "                    if (cb.x < nx - 0.5 || cb.x + cb.width > nx + needW + 0.5\n"
                + "                            || cb.y < ny - 0.5 || cb.y + cb.height > ny + needH + 0.5) bad++;\n"
                + "                }\n"
                + "            }\n"
                + "            return bad;\n"
                + "        }\n"
                + "        // Edge labels carry Arabic, which Graphviz cannot measure, so they\n"
                + "        // can land on top of their own line. A patch of background behind\n"
                + "        // each label keeps the line readable through it.\n"
                + "        function maskEdgeLabels(svg) {\n"
                + "            var texts = svg.querySelectorAll('g.edge text');\n"
                + "            for (var i = 0; i < texts.length; i++) {\n"
                + "                var t = texts[i], b = t.getBBox();\n"
                + "                if (!b || !b.width) continue;\n"
                + "                var r = document.createElementNS(SVGNS, 'rect');\n"
                + "                r.setAttribute('x', b.x - 4);\n"
                + "                r.setAttribute('y', b.y - 2);\n"
                + "                r.setAttribute('width', b.width + 8);\n"
                + "                r.setAttribute('height', b.height + 4);\n"
                + "                r.setAttribute('rx', 4);\n"
                + "                r.setAttribute('fill', bgColor);\n"
                + "                t.parentNode.insertBefore(r, t);\n"
                + "            }\n"
                + "        }\n"
                + "        function layout(svg) {\n"
                + "            var bad = fixNodes(svg);\n"
                + "            maskEdgeLabels(svg);\n"
                + "            var bb = svg.getBBox();\n"
                + "            var pad = 8;\n"
                + "            natW = Math.ceil(bb.width + pad * 2);\n"
                + "            natH = Math.ceil(bb.height + pad * 2);\n"
                + "            svg.setAttribute('viewBox', (bb.x - pad) + ' ' + (bb.y - pad)\n"
                + "                + ' ' + (bb.width + pad * 2) + ' ' + (bb.height + pad * 2));\n"
                + "            svg.removeAttribute('width');\n"
                + "            svg.removeAttribute('height');\n"
                + "            var check = document.getElementById('layoutcheck');\n"
                + "            if (check) {\n"
                + "                check.setAttribute('data-violations', String(bad));\n"
                + "                check.textContent = 'text outside its node: ' + bad;\n"
                + "            }\n"
                + "            document.title = 'VIOLATIONS=' + bad + ' NATW=' + natW;\n"
                + "            document.getElementById('zoom').style.display = 'flex';\n"
                + "            // Opens fitted to the screen, so the whole picture is visible;\n"
                + "            // the other button shows it at its real size for reading.\n"
                + "            setZoom(true);\n"
                + "        }\n"
                + "        (function () {\n"
                + "            var explain = document.getElementById('explain');\n"
                + "            if (explain) explain.innerHTML = decode(base64Explain);\n"
                + "            var dot = decode(base64Dot);\n"
                + "            function render() {\n"
                + "                if (typeof Viz === 'undefined') {\n"
                + "                    document.getElementById('graph').innerHTML =\n"
                + "                        '<div class=\"error\">Graph library missing from assets.</div>';\n"
                + "                    return;\n"
                + "                }\n"
                + "                Viz.instance().then(function (viz) {\n"
                + "                    var svg = viz.renderSVGElement(dot);\n"
                + "                    var graphDiv = document.getElementById('graph');\n"
                + "                    graphDiv.innerHTML = '';\n"
                + "                    graphDiv.appendChild(svg);\n"
                + "                    layout(svg);\n"
                + "                }).catch(function (err) {\n"
                + "                    document.getElementById('graph').innerHTML =\n"
                + "                        '<div class=\"error\"></div>';\n"
                + "                    document.querySelector('#graph .error').textContent = String(err.message);\n"
                + "                });\n"
                + "            }\n"
                + "            if (window.Viz) render();\n"
                + "            else { window.onload = render; setTimeout(render, 4000); }\n"
                + "        })();\n"
                + "    </script>\n"
                + "</body>\n"
                + "</html>";
    }
}
