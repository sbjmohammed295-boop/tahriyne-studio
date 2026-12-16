package io.github.abdurazaaqmohammed.util.text;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads and writes Android binary XML (AXML), the chunked format Android actually parses.
 *
 * <p>This exists because the manifest editor used to write an <em>ABX</em> stream (a different,
 * MT-style format with its own magic) into AndroidManifest.xml. Android cannot read that, so the
 * APK's manifest became unreadable even though the bytes were written. Everything here follows the
 * real format: the resource chunk header, the string pool, the resource map, the namespace and
 * element chunks, and typed attribute values.
 *
 * <p>Pure Java on purpose: no Android classes, so the encoder can be compiled and round-tripped on
 * a desktop JVM against a real APK manifest before it is ever shipped.
 */
public final class AxmlCodec {

    public static final int TYPE_REFERENCE = 0x01;
    public static final int TYPE_ATTRIBUTE = 0x02;
    public static final int TYPE_STRING = 0x03;
    public static final int TYPE_FLOAT = 0x04;
    public static final int TYPE_INT_DEC = 0x10;
    public static final int TYPE_INT_HEX = 0x11;
    public static final int TYPE_INT_BOOLEAN = 0x12;
    public static final int TYPE_INT_COLOR_ARGB8 = 0x1c;
    public static final int TYPE_INT_COLOR_RGB8 = 0x1d;
    public static final int TYPE_INT_COLOR_ARGB4 = 0x1e;
    public static final int TYPE_INT_COLOR_RGB4 = 0x1f;

    private static final int RES_XML_TYPE = 0x0003;
    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_XML_RESOURCE_MAP_TYPE = 0x0180;
    private static final int RES_XML_START_NAMESPACE_TYPE = 0x0100;
    private static final int RES_XML_END_NAMESPACE_TYPE = 0x0101;
    private static final int RES_XML_START_ELEMENT_TYPE = 0x0102;
    private static final int RES_XML_END_ELEMENT_TYPE = 0x0103;
    private static final int RES_XML_CDATA_TYPE = 0x0104;
    private static final int UTF8_FLAG = 1 << 8;
    private static final int NO_ENTRY = 0xFFFFFFFF;

    private AxmlCodec() {
    }

    // ------------------------------------------------------------------ model

    /** One attribute: namespace, name, its resource id when the original had one, and its typed value. */
    public static final class Attribute {
        public String namespace = "";
        public String name = "";
        public int nameResId;
        /** Raw string the file stored for this attribute, or null when it had none. */
        public String rawValue;
        public int type = TYPE_STRING;
        public int data;

        public Attribute copy() {
            Attribute a = new Attribute();
            a.namespace = namespace;
            a.name = name;
            a.nameResId = nameResId;
            a.rawValue = rawValue;
            a.type = type;
            a.data = data;
            return a;
        }
    }

    /** An element, its attributes, and its children (elements or text). */
    public static final class Element {
        public String namespace = "";
        public String name = "";
        public final List<Attribute> attributes = new ArrayList<>();
        public final List<Object> children = new ArrayList<>();

        public Element copy() {
            Element e = new Element();
            e.namespace = namespace;
            e.name = name;
            for (Attribute a : attributes) e.attributes.add(a.copy());
            for (Object child : children) {
                e.children.add(child instanceof Element element ? element.copy() : child);
            }
            return e;
        }

        public Attribute attribute(String namespace, String name) {
            for (Attribute a : attributes) {
                if (a.name.equals(name) && a.namespace.equals(namespace)) return a;
            }
            return null;
        }
    }

    /** A whole document: the namespace declarations and the root element. */
    public static final class Document {
        public final List<String[]> namespaces = new ArrayList<>();
        public Element root;

        /** prefix -> uri, including the default namespace under the empty prefix. */
        public Map<String, String> namespaceMap() {
            Map<String, String> map = new LinkedHashMap<>();
            for (String[] pair : namespaces) map.put(pair[0], pair[1]);
            return map;
        }

        public Document copy() {
            Document d = new Document();
            for (String[] pair : namespaces) d.namespaces.add(new String[]{pair[0], pair[1]});
            d.root = root == null ? null : root.copy();
            return d;
        }
    }

    // ------------------------------------------------------------------ decode

    /** Parses AXML bytes into the document model. Throws when the bytes are not AXML at all. */
    public static Document decode(byte[] axml) throws IOException {
        if (axml == null || axml.length < 8) throw new IOException("Not binary XML: too short");
        int fileType = u16(axml, 0);
        int fileHeader = u16(axml, 2);
        int fileSize = (int) u32(axml, 4);
        if (fileType != RES_XML_TYPE) {
            throw new IOException(String.format(Locale.US,
                    "Not binary XML: chunk type 0x%04x (an ABX or plain-text file is not AXML)", fileType));
        }
        if (fileHeader < 8 || fileSize > axml.length) throw new IOException("Binary XML header is inconsistent");

        List<String> pool = new ArrayList<>();
        int[] resourceMap = new int[0];
        Document doc = new Document();
        List<Element> stack = new ArrayList<>();

        int offset = fileHeader;
        while (offset + 8 <= fileSize) {
            int type = u16(axml, offset);
            int headerSize = u16(axml, offset + 2);
            int size = (int) u32(axml, offset + 4);
            if (headerSize < 8 || size < headerSize || offset + size > fileSize) break;
            switch (type) {
                case RES_STRING_POOL_TYPE: {
                    pool = readStringPool(axml, offset);
                    break;
                }
                case RES_XML_RESOURCE_MAP_TYPE: {
                    int count = (size - headerSize) / 4;
                    resourceMap = new int[Math.max(0, count)];
                    for (int i = 0; i < count; i++) resourceMap[i] = (int) u32(axml, offset + headerSize + i * 4);
                    break;
                }
                case RES_XML_START_NAMESPACE_TYPE: {
                    // header is type+headerSize+size+lineNumber+comment (16 bytes); prefix and uri follow.
                    String prefix = str(pool, (int) u32(axml, offset + headerSize));
                    String uri = str(pool, (int) u32(axml, offset + headerSize + 4));
                    doc.namespaces.add(new String[]{prefix == null ? "" : prefix, uri == null ? "" : uri});
                    break;
                }
                case RES_XML_START_ELEMENT_TYPE: {
                    int p = offset + headerSize;
                    Element element = new Element();
                    element.namespace = nullToEmpty(str(pool, (int) u32(axml, p)));
                    element.name = nullToEmpty(str(pool, (int) u32(axml, p + 4)));
                    int attributeStart = u16(axml, p + 8);
                    int attributeSize = u16(axml, p + 10);
                    int attributeCount = u16(axml, p + 12);
                    if (attributeSize < 20) attributeSize = 20;
                    int base = offset + headerSize + attributeStart;
                    for (int i = 0; i < attributeCount; i++) {
                        int a = base + i * attributeSize;
                        if (a + 20 > offset + size) break;
                        Attribute attribute = new Attribute();
                        attribute.namespace = nullToEmpty(str(pool, (int) u32(axml, a)));
                        int nameIndex = (int) u32(axml, a + 4);
                        attribute.name = nullToEmpty(str(pool, nameIndex));
                        attribute.nameResId = nameIndex >= 0 && nameIndex < resourceMap.length ? resourceMap[nameIndex] : 0;
                        int rawIndex = (int) u32(axml, a + 8);
                        attribute.rawValue = rawIndex == -1 ? null : str(pool, rawIndex);
                        attribute.type = axml[a + 15] & 0xFF;
                        attribute.data = (int) u32(axml, a + 16);
                        element.attributes.add(attribute);
                    }
                    if (!stack.isEmpty()) stack.get(stack.size() - 1).children.add(element);
                    else if (doc.root == null) doc.root = element;
                    stack.add(element);
                    break;
                }
                case RES_XML_END_ELEMENT_TYPE: {
                    if (!stack.isEmpty()) stack.remove(stack.size() - 1);
                    break;
                }
                case RES_XML_CDATA_TYPE: {
                    String text = str(pool, (int) u32(axml, offset + headerSize));
                    if (!stack.isEmpty() && text != null) stack.get(stack.size() - 1).children.add(text);
                    break;
                }
                default:
                    break;
            }
            offset += size;
        }
        if (doc.root == null) throw new IOException("Binary XML has no root element");
        return doc;
    }

    private static List<String> readStringPool(byte[] b, int offset) throws IOException {
        int headerSize = u16(b, offset + 2);
        int size = (int) u32(b, offset + 4);
        int count = (int) u32(b, offset + 8);
        int flags = (int) u32(b, offset + 16);
        int stringsStart = (int) u32(b, offset + 20);
        boolean utf8 = (flags & UTF8_FLAG) != 0;
        List<String> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int stringOffset = (int) u32(b, offset + headerSize + i * 4);
            int at = offset + stringsStart + stringOffset;
            if (at < 0 || at >= offset + size) {
                out.add("");
                continue;
            }
            if (utf8) {
                int[] cursor = new int[]{at};
                readLength8(b, cursor);
                int byteLength = readLength8(b, cursor);
                if (cursor[0] + byteLength > b.length) throw new IOException("String pool overruns the file");
                out.add(new String(b, cursor[0], byteLength, StandardCharsets.UTF_8));
            } else {
                int length = u16(b, at);
                int cursor = at + 2;
                if ((length & 0x8000) != 0) {
                    length = ((length & 0x7FFF) << 16) | u16(b, cursor);
                    cursor += 2;
                }
                if (cursor + length * 2 > b.length) throw new IOException("String pool overruns the file");
                out.add(new String(b, cursor, length * 2, StandardCharsets.UTF_16LE));
            }
        }
        return out;
    }

    private static int readLength8(byte[] b, int[] cursor) {
        int length = b[cursor[0]++] & 0xFF;
        if ((length & 0x80) != 0) length = ((length & 0x7F) << 8) | (b[cursor[0]++] & 0xFF);
        return length;
    }

    // ------------------------------------------------------------------ encode

    /**
     * Writes the document back as AXML.
     *
     * <p>The string pool puts every attribute name first, because the resource map is an array
     * parallel to those indices; the rest of the strings follow in first-use order. Namespace
     * declarations are written as namespace chunks before the root, which is where Android looks
     * for them.
     */
    public static byte[] encode(Document doc) throws IOException {
        if (doc == null || doc.root == null) throw new IOException("Nothing to encode: no root element");

        List<String> attributeNames = new ArrayList<>();
        Map<String, Integer> attributeNameRes = new LinkedHashMap<>();
        collectAttributeNames(doc.root, attributeNames, attributeNameRes);

        StringPool pool = new StringPool();
        int[] resourceMap = new int[attributeNames.size()];
        for (int i = 0; i < attributeNames.size(); i++) {
            String name = attributeNames.get(i);
            pool.index(name);
            Integer id = attributeNameRes.get(name);
            resourceMap[i] = id == null ? 0 : id;
        }
        for (String[] ns : doc.namespaces) {
            pool.index(ns[0]);
            pool.index(ns[1]);
        }

        ByteArrayOutputStream body = new ByteArrayOutputStream(4096);

        for (String[] ns : doc.namespaces) {
            writeChunk(body, RES_XML_START_NAMESPACE_TYPE, 0x18, out -> {
                writeInt(out, 0);
                writeInt(out, NO_ENTRY);
                writeInt(out, pool.index(ns[0]));
                writeInt(out, pool.index(ns[1]));
            });
        }
        writeElement(body, doc.root, pool);
        for (int i = doc.namespaces.size() - 1; i >= 0; i--) {
            String[] ns = doc.namespaces.get(i);
            writeChunk(body, RES_XML_END_NAMESPACE_TYPE, 0x18, out -> {
                writeInt(out, 0);
                writeInt(out, NO_ENTRY);
                writeInt(out, pool.index(ns[0]));
                writeInt(out, pool.index(ns[1]));
            });
        }

        byte[] poolBytes = pool.toBytes();
        byte[] resourceBytes = resourceMapBytes(resourceMap);
        byte[] bodyBytes = body.toByteArray();
        int total = 8 + poolBytes.length + resourceBytes.length + bodyBytes.length;

        ByteArrayOutputStream out = new ByteArrayOutputStream(total);
        writeShort(out, RES_XML_TYPE);
        writeShort(out, 8);
        writeInt(out, total);
        out.write(poolBytes, 0, poolBytes.length);
        out.write(resourceBytes, 0, resourceBytes.length);
        out.write(bodyBytes, 0, bodyBytes.length);
        return out.toByteArray();
    }

    private static void collectAttributeNames(Element element, List<String> names, Map<String, Integer> resIds) {
        for (Attribute a : element.attributes) {
            if (!names.contains(a.name)) {
                names.add(a.name);
                resIds.put(a.name, a.nameResId);
            } else if (a.nameResId != 0) {
                resIds.put(a.name, a.nameResId);
            }
        }
        for (Object child : element.children) {
            if (child instanceof Element e) collectAttributeNames(e, names, resIds);
        }
    }

    private static void writeElement(ByteArrayOutputStream out, Element element, StringPool pool) throws IOException {
        writeChunk(out, RES_XML_START_ELEMENT_TYPE, 0x24 + element.attributes.size() * 20, sink -> {
            writeInt(sink, 0);
            writeInt(sink, NO_ENTRY);
            writeInt(sink, element.namespace.isEmpty() ? NO_ENTRY : pool.index(element.namespace));
            writeInt(sink, pool.index(element.name));
            writeShort(sink, 20);
            writeShort(sink, 20);
            writeShort(sink, element.attributes.size());
            writeShort(sink, 0);
            writeShort(sink, 0);
            writeShort(sink, 0);
            for (Attribute a : element.attributes) {
                writeInt(sink, a.namespace.isEmpty() ? NO_ENTRY : pool.index(a.namespace));
                writeInt(sink, pool.index(a.name));
                writeInt(sink, a.rawValue == null ? NO_ENTRY : pool.index(a.rawValue));
                writeShort(sink, 8);
                sink.write(0);
                sink.write(a.type);
                // For a string attribute the data field is the string pool index, never a literal.
                writeInt(sink, a.type == TYPE_STRING
                        ? pool.index(a.rawValue == null ? "" : a.rawValue) : a.data);
            }
        });
        for (Object child : element.children) {
            if (child instanceof Element e) {
                writeElement(out, e, pool);
            } else if (child != null) {
                String text = child.toString();
                if (text.trim().isEmpty()) continue;
                int index = pool.index(text);
                writeChunk(out, RES_XML_CDATA_TYPE, 0x1C, sink -> {
                    writeInt(sink, 0);
                    writeInt(sink, NO_ENTRY);
                    writeInt(sink, index);
                    writeShort(sink, 8);
                    sink.write(0);
                    sink.write(TYPE_STRING);
                    writeInt(sink, index);
                });
            }
        }
        writeChunk(out, RES_XML_END_ELEMENT_TYPE, 0x18, sink -> {
            writeInt(sink, 0);
            writeInt(sink, NO_ENTRY);
            writeInt(sink, element.namespace.isEmpty() ? NO_ENTRY : pool.index(element.namespace));
            writeInt(sink, pool.index(element.name));
        });
    }

    private interface Body {
        void write(ByteArrayOutputStream out) throws IOException;
    }

    private static void writeChunk(ByteArrayOutputStream out, int type, int size, Body body) throws IOException {
        writeShort(out, type);
        writeShort(out, 0x10);
        writeInt(out, size);
        body.write(out);
    }

    private static byte[] resourceMapBytes(int[] ids) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeShort(out, RES_XML_RESOURCE_MAP_TYPE);
        writeShort(out, 8);
        writeInt(out, 8 + ids.length * 4);
        for (int id : ids) writeInt(out, id);
        return out.toByteArray();
    }

    /** Ordered, de-duplicated string pool written as a UTF-8 pool chunk. */
    private static final class StringPool {
        private final List<String> strings = new ArrayList<>();
        private final Map<String, Integer> index = new LinkedHashMap<>();

        int index(String value) {
            String safe = value == null ? "" : value;
            Integer existing = index.get(safe);
            if (existing != null) return existing;
            int next = strings.size();
            strings.add(safe);
            index.put(safe, next);
            return next;
        }

        byte[] toBytes() {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            int[] offsets = new int[strings.size()];
            for (int i = 0; i < strings.size(); i++) {
                offsets[i] = data.size();
                byte[] utf8 = strings.get(i).getBytes(StandardCharsets.UTF_8);
                int charLength = strings.get(i).length();
                writeLength8(data, charLength);
                writeLength8(data, utf8.length);
                data.write(utf8, 0, utf8.length);
                data.write(0);
            }
            while (data.size() % 4 != 0) data.write(0);

            int headerSize = 0x1C;
            int stringsStart = headerSize + strings.size() * 4;
            int size = stringsStart + data.size();
            ByteArrayOutputStream out = new ByteArrayOutputStream(size);
            writeShort(out, RES_STRING_POOL_TYPE);
            writeShort(out, headerSize);
            writeInt(out, size);
            writeInt(out, strings.size());
            writeInt(out, 0);
            writeInt(out, UTF8_FLAG);
            writeInt(out, stringsStart);
            writeInt(out, 0);
            for (int offset : offsets) writeInt(out, offset);
            byte[] bytes = data.toByteArray();
            out.write(bytes, 0, bytes.length);
            return out.toByteArray();
        }

        private static void writeLength8(ByteArrayOutputStream out, int length) {
            if (length > 0x7F) {
                out.write(((length >> 8) & 0x7F) | 0x80);
                out.write(length & 0xFF);
            } else {
                out.write(length);
            }
        }
    }

    // ------------------------------------------------------------------ text in and out

    /** Parses ordinary XML text (what the editor shows) into the document model. */
    public static Document parseText(String xml) throws IOException {
        if (xml == null) throw new IOException("No text to parse");
        Document doc = new Document();
        List<Element> stack = new ArrayList<>();
        int i = 0;
        int length = xml.length();
        while (i < length) {
            char c = xml.charAt(i);
            if (c == '<') {
                if (xml.startsWith("<!--", i)) {
                    int end = xml.indexOf("-->", i + 4);
                    if (end < 0) throw new IOException("Unterminated comment");
                    i = end + 3;
                } else if (xml.startsWith("<![CDATA[", i)) {
                    int end = xml.indexOf("]]>", i + 9);
                    if (end < 0) throw new IOException("Unterminated CDATA section");
                    if (!stack.isEmpty()) stack.get(stack.size() - 1).children.add(xml.substring(i + 9, end));
                    i = end + 3;
                } else if (xml.startsWith("<?", i)) {
                    int end = xml.indexOf("?>", i + 2);
                    if (end < 0) throw new IOException("Unterminated declaration");
                    i = end + 2;
                } else if (xml.startsWith("<!", i)) {
                    int end = xml.indexOf('>', i + 2);
                    if (end < 0) throw new IOException("Unterminated directive");
                    i = end + 1;
                } else if (xml.startsWith("</", i)) {
                    int end = xml.indexOf('>', i + 2);
                    if (end < 0) throw new IOException("Unterminated end tag");
                    String name = xml.substring(i + 2, end).trim();
                    if (stack.isEmpty()) throw new IOException("End tag without a start: " + name);
                    Element open = stack.remove(stack.size() - 1);
                    if (!open.name.equals(name)) {
                        throw new IOException("Mismatched end tag: expected </" + open.name + "> but found </" + name + ">");
                    }
                    i = end + 1;
                } else {
                    int end = findTagEnd(xml, i);
                    String inside = xml.substring(i + 1, end);
                    boolean selfClosing = inside.endsWith("/");
                    if (selfClosing) inside = inside.substring(0, inside.length() - 1);
                    i = end + 1;
                    Element element = new Element();
                    int cursor = 0;
                    int nameEnd = 0;
                    while (nameEnd < inside.length() && !Character.isWhitespace(inside.charAt(nameEnd))) nameEnd++;
                    String rawName = inside.substring(0, nameEnd);
                    element.name = localPart(rawName);
                    cursor = nameEnd;
                    Map<String, String> pendingNamespaces = new LinkedHashMap<>();
                    while (cursor < inside.length()) {
                        while (cursor < inside.length() && Character.isWhitespace(inside.charAt(cursor))) cursor++;
                        if (cursor >= inside.length()) break;
                        int eq = inside.indexOf('=', cursor);
                        if (eq < 0) throw new IOException("Attribute without a value in <" + rawName + ">");
                        String attrName = inside.substring(cursor, eq).trim();
                        cursor = eq + 1;
                        while (cursor < inside.length() && Character.isWhitespace(inside.charAt(cursor))) cursor++;
                        if (cursor >= inside.length()) throw new IOException("Attribute without a value in <" + rawName + ">");
                        char quote = inside.charAt(cursor);
                        if (quote != '"' && quote != '\'') throw new IOException("Attribute value is not quoted in <" + rawName + ">");
                        int valueEnd = inside.indexOf(quote, cursor + 1);
                        if (valueEnd < 0) throw new IOException("Unterminated attribute value in <" + rawName + ">");
                        String value = unescape(inside.substring(cursor + 1, valueEnd));
                        cursor = valueEnd + 1;
                        if (attrName.equals("xmlns")) {
                            pendingNamespaces.put("", value);
                            // Declarations on this tag bind its own attribute prefixes, so they are
                            // registered before the attributes below are resolved.
                            addNamespace(doc, "", value);
                        } else if (attrName.startsWith("xmlns:")) {
                            pendingNamespaces.put(attrName.substring(6), value);
                            addNamespace(doc, attrName.substring(6), value);
                        } else {
                            Attribute attribute = new Attribute();
                            attribute.name = localPart(attrName);
                            attribute.namespace = uriForPrefix(doc, attrName);
                            attribute.rawValue = value;
                            attribute.type = TYPE_STRING;
                            element.attributes.add(attribute);
                        }
                    }
                    for (Map.Entry<String, String> ns : pendingNamespaces.entrySet()) {
                        boolean known = false;
                        for (String[] existing : doc.namespaces) {
                            if (existing[0].equals(ns.getKey()) && existing[1].equals(ns.getValue())) known = true;
                        }
                        if (!known) doc.namespaces.add(new String[]{ns.getKey(), ns.getValue()});
                    }
                    element.namespace = uriForPrefix(doc, rawName);
                    if (!stack.isEmpty()) stack.get(stack.size() - 1).children.add(element);
                    else if (doc.root == null) doc.root = element;
                    else throw new IOException("More than one root element");
                    if (!selfClosing) stack.add(element);
                }
            } else {
                int next = xml.indexOf('<', i);
                if (next < 0) next = length;
                String text = xml.substring(i, next);
                if (!stack.isEmpty() && !text.trim().isEmpty()) {
                    stack.get(stack.size() - 1).children.add(unescape(text));
                }
                i = next;
            }
        }
        if (!stack.isEmpty()) throw new IOException("Unclosed element: <" + stack.get(stack.size() - 1).name + ">");
        if (doc.root == null) throw new IOException("No root element");
        return doc;
    }

    private static void addNamespace(Document doc, String prefix, String uri) {
        for (String[] ns : doc.namespaces) {
            if (ns[0].equals(prefix) && ns[1].equals(uri)) return;
        }
        doc.namespaces.add(new String[]{prefix, uri});
    }

    private static String localPart(String qualified) {
        int colon = qualified.indexOf(':');
        return colon > 0 && colon < qualified.length() - 1 ? qualified.substring(colon + 1) : qualified;
    }

    /** The namespace URI a prefixed name is bound to, or empty for an unprefixed name. */
    private static String uriForPrefix(Document doc, String qualified) {
        int colon = qualified.indexOf(':');
        if (colon <= 0) return "";
        String prefix = qualified.substring(0, colon);
        for (String[] ns : doc.namespaces) {
            if (ns[0].equals(prefix)) return ns[1];
        }
        return "";
    }

    private static int findTagEnd(String xml, int start) throws IOException {
        char quote = 0;
        for (int i = start + 1; i < xml.length(); i++) {
            char c = xml.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        throw new IOException("Unterminated tag");
    }

    private static String unescape(String value) {
        if (value.indexOf('&') < 0) return value;
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '&') {
                sb.append(c);
                continue;
            }
            int semi = value.indexOf(';', i);
            if (semi < 0) {
                sb.append(c);
                continue;
            }
            String entity = value.substring(i + 1, semi);
            switch (entity) {
                case "amp": sb.append('&'); break;
                case "lt": sb.append('<'); break;
                case "gt": sb.append('>'); break;
                case "quot": sb.append('"'); break;
                case "apos": sb.append('\''); break;
                default:
                    if (entity.startsWith("#x") || entity.startsWith("#X")) {
                        try {
                            sb.append((char) Integer.parseInt(entity.substring(2), 16));
                        } catch (NumberFormatException e) {
                            sb.append('&').append(entity).append(';');
                        }
                    } else if (entity.startsWith("#")) {
                        try {
                            sb.append((char) Integer.parseInt(entity.substring(1)));
                        } catch (NumberFormatException e) {
                            sb.append('&').append(entity).append(';');
                        }
                    } else {
                        sb.append('&').append(entity).append(';');
                    }
                    break;
            }
            i = semi;
        }
        return sb.toString();
    }

    private static String escape(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                default: sb.append(c); break;
            }
        }
        return sb.toString();
    }

    /** Renders the document as the XML text the editor shows. */
    public static String toText(Document doc) {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        Map<String, String> namespaces = doc.namespaceMap();
        if (doc.root != null) renderElement(sb, doc.root, namespaces, 0);
        return sb.toString();
    }

    private static void renderElement(StringBuilder sb, Element element, Map<String, String> namespaces, int depth) {
        for (int i = 0; i < depth; i++) sb.append('\t');
        sb.append('<').append(element.name);
        Map<String, String> declared = new LinkedHashMap<>();
        if (depth == 0) {
            for (Map.Entry<String, String> ns : namespaces.entrySet()) {
                if (ns.getKey().isEmpty()) declared.put("xmlns", ns.getValue());
                else declared.put("xmlns:" + ns.getKey(), ns.getValue());
            }
        }
        List<String> attributes = new ArrayList<>();
        for (Map.Entry<String, String> ns : declared.entrySet()) {
            attributes.add(ns.getKey() + "=\"" + escape(ns.getValue()) + "\"");
        }
        for (Attribute a : element.attributes) {
            String prefix = prefixFor(namespaces, a.namespace);
            String name = prefix.isEmpty() ? a.name : prefix + ":" + a.name;
            attributes.add(name + "=\"" + escape(valueOf(a)) + "\"");
        }
        for (String attribute : attributes) sb.append(' ').append(attribute);
        if (element.children.isEmpty()) {
            sb.append(" />\n");
            return;
        }
        sb.append(">\n");
        for (Object child : element.children) {
            if (child instanceof Element e) {
                renderElement(sb, e, namespaces, depth + 1);
            } else if (child != null && !child.toString().trim().isEmpty()) {
                for (int i = 0; i <= depth; i++) sb.append('\t');
                sb.append(escape(child.toString().trim())).append('\n');
            }
        }
        for (int i = 0; i < depth; i++) sb.append('\t');
        sb.append("</").append(element.name).append(">\n");
    }

    private static String prefixFor(Map<String, String> namespaces, String uri) {
        if (uri == null || uri.isEmpty()) return "";
        for (Map.Entry<String, String> ns : namespaces.entrySet()) {
            if (ns.getValue().equals(uri)) return ns.getKey();
        }
        return "";
    }

    /** The text form of an attribute value, resolved from the raw string or the typed value. */
    public static String valueOf(Attribute a) {
        if (a.rawValue != null && !a.rawValue.isEmpty()) return a.rawValue;
        switch (a.type) {
            case TYPE_STRING:
                return a.rawValue == null ? "" : a.rawValue;
            case TYPE_INT_BOOLEAN:
                return a.data != 0 ? "true" : "false";
            case TYPE_INT_DEC:
                return Integer.toString(a.data);
            case TYPE_INT_HEX:
                return "0x" + Integer.toHexString(a.data);
            case TYPE_REFERENCE:
                return String.format(Locale.US, "@0x%08x", a.data);
            case TYPE_ATTRIBUTE:
                return String.format(Locale.US, "?0x%08x", a.data);
            case TYPE_FLOAT:
                return Float.toString(Float.intBitsToFloat(a.data));
            case TYPE_INT_COLOR_ARGB8:
                return String.format(Locale.US, "#%08x", a.data);
            case TYPE_INT_COLOR_RGB8:
                return String.format(Locale.US, "#%06x", a.data & 0xFFFFFF);
            case TYPE_INT_COLOR_ARGB4:
                return String.format(Locale.US, "#%04x", a.data & 0xFFFF);
            case TYPE_INT_COLOR_RGB4:
                return String.format(Locale.US, "#%03x", a.data & 0xFFF);
            default:
                return a.rawValue == null ? "" : a.rawValue;
        }
    }

    // ------------------------------------------------------------------ typing and verification

    /**
     * Gives every attribute the type and resource id the original file had, so an untouched
     * attribute is written back byte-for-byte identical and only the edited ones are re-typed.
     */
    public static void inheritTypes(Document requested, Document original) {
        if (requested == null || original == null || requested.root == null || original.root == null) return;
        inheritTypes(requested.root, original.root);
    }

    private static void inheritTypes(Element requested, Element original) {
        for (Attribute a : requested.attributes) {
            Attribute source = original.attribute(a.namespace, a.name);
            if (source == null) continue;
            a.nameResId = source.nameResId;
            String mine = valueOf(a);
            String theirs = valueOf(source);
            if (mine.equals(theirs)) {
                a.type = source.type;
                a.data = source.data;
                // Keep the original's raw-text presence so an untouched attribute is written back exactly
                // as it was; a decoded string attribute may carry no raw text at all.
                a.rawValue = source.rawValue;
                if (a.type == TYPE_STRING && (a.rawValue == null || a.rawValue.isEmpty())) a.rawValue = theirs;
            } else {
                typeFromText(a, mine);
            }
        }
        // Repeated siblings (uses-permission, activity, intent-filter...) each inherit from their own
        // counterpart, so a match is consumed once and never reused by a later sibling.
        List<Element> originalChildren = new ArrayList<>();
        for (Object child : original.children) if (child instanceof Element e) originalChildren.add(e);
        boolean[] used = new boolean[originalChildren.size()];
        int index = 0;
        for (Object child : requested.children) {
            if (!(child instanceof Element e)) continue;
            int best = -1;
            int bestScore = 0;
            for (int i = 0; i < originalChildren.size(); i++) {
                if (used[i]) continue;
                Element candidate = originalChildren.get(i);
                if (!candidate.name.equals(e.name) || !candidate.namespace.equals(e.namespace)) continue;
                int score = 1;
                if (sameNameValue(candidate, e)) {
                    score = 3;
                } else if (i == index) {
                    score = 2;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = i;
                }
                if (bestScore == 3) break;
            }
            if (best >= 0) {
                used[best] = true;
                inheritTypes(e, originalChildren.get(best));
            }
            index++;
        }
    }

    /** True when two elements carry the same identity attribute, such as android:name. */
    private static boolean sameNameValue(Element a, Element b) {
        for (Attribute attribute : a.attributes) {
            if (!attribute.name.equals("name")) continue;
            Attribute other = b.attribute(attribute.namespace, attribute.name);
            if (other != null && valueOf(attribute).equals(valueOf(other))) return true;
        }
        return false;
    }

    /** Types a value that was edited or added, from what the text looks like. */
    public static void typeFromText(Attribute a, String value) {
        String v = value == null ? "" : value.trim();
        a.rawValue = value;
        if (v.startsWith("@0x") || v.startsWith("@0X")) {
            try {
                a.type = TYPE_REFERENCE;
                a.data = (int) Long.parseLong(v.substring(3), 16);
                return;
            } catch (NumberFormatException ignored) {
            }
        }
        if (v.startsWith("?0x") || v.startsWith("?0X")) {
            try {
                a.type = TYPE_ATTRIBUTE;
                a.data = (int) Long.parseLong(v.substring(3), 16);
                return;
            } catch (NumberFormatException ignored) {
            }
        }
        if (v.equals("true") || v.equals("false")) {
            a.type = TYPE_INT_BOOLEAN;
            a.data = v.equals("true") ? -1 : 0;
            return;
        }
        if (v.matches("#[0-9a-fA-F]{8}")) {
            a.type = TYPE_INT_COLOR_ARGB8;
            a.data = (int) Long.parseLong(v.substring(1), 16);
            return;
        }
        if (v.matches("#[0-9a-fA-F]{6}")) {
            a.type = TYPE_INT_COLOR_RGB8;
            a.data = (int) Long.parseLong(v.substring(1), 16) | 0xFF000000;
            return;
        }
        if (v.matches("-?\\d+")) {
            try {
                a.type = TYPE_INT_DEC;
                a.data = Integer.parseInt(v);
                return;
            } catch (NumberFormatException ignored) {
            }
        }
        if (v.matches("-?\\d+\\.\\d+([eE][-+]?\\d+)?")) {
            try {
                a.type = TYPE_FLOAT;
                a.data = Float.floatToIntBits(Float.parseFloat(v));
                return;
            } catch (NumberFormatException ignored) {
            }
        }
        a.type = TYPE_STRING;
        a.data = 0;
    }

    /**
     * Reads the bytes back and compares them with what was asked for.
     *
     * @return null when the written file says exactly what the edit said, otherwise the reason
     */
    public static String verify(Document requested, byte[] written) {
        Document read;
        try {
            read = decode(written);
        } catch (Exception error) {
            return "the written file does not parse as binary XML: " + error.getMessage();
        }
        List<String> expectedNs = namespaceList(requested);
        List<String> actualNs = namespaceList(read);
        if (!expectedNs.equals(actualNs)) {
            return "namespaces differ: expected " + expectedNs + " but the file has " + actualNs;
        }
        return compareElements(requested.root, read.root, "root");
    }

    private static List<String> namespaceList(Document doc) {
        List<String> out = new ArrayList<>();
        for (String[] pair : doc.namespaces) out.add(pair[0] + "=" + pair[1]);
        java.util.Collections.sort(out);
        return out;
    }

    private static String compareElements(Element expected, Element actual, String path) {
        if (actual == null) return "element missing at " + path;
        if (!expected.name.equals(actual.name)) {
            return "element name differs at " + path + ": expected " + expected.name + " but the file has " + actual.name;
        }
        if (!expected.namespace.equals(actual.namespace)) {
            return "element namespace differs at " + path;
        }
        if (expected.attributes.size() != actual.attributes.size()) {
            return "attribute count differs at " + path + ": expected " + expected.attributes.size()
                    + " but the file has " + actual.attributes.size();
        }
        for (Attribute a : expected.attributes) {
            Attribute written = actual.attribute(a.namespace, a.name);
            if (written == null) return "attribute " + a.name + " missing at " + path;
            String want = valueOf(a);
            String got = valueOf(written);
            if (!want.equals(got)) {
                return "attribute " + a.name + " at " + path + " reads back as \"" + got + "\" instead of \"" + want + "\"";
            }
        }
        List<Element> expectedChildren = new ArrayList<>();
        for (Object child : expected.children) if (child instanceof Element e) expectedChildren.add(e);
        List<Element> actualChildren = new ArrayList<>();
        for (Object child : actual.children) if (child instanceof Element e) actualChildren.add(e);
        if (expectedChildren.size() != actualChildren.size()) {
            return "child count differs at " + path + ": expected " + expectedChildren.size()
                    + " but the file has " + actualChildren.size();
        }
        for (int i = 0; i < expectedChildren.size(); i++) {
            String problem = compareElements(expectedChildren.get(i), actualChildren.get(i),
                    path + "/" + expectedChildren.get(i).name);
            if (problem != null) return problem;
        }
        return null;
    }

    // ------------------------------------------------------------------ bytes

    private static int u16(byte[] b, int at) {
        return (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int at) {
        return (b[at] & 0xFFL) | ((b[at + 1] & 0xFFL) << 8) | ((b[at + 2] & 0xFFL) << 16) | ((b[at + 3] & 0xFFL) << 24);
    }

    private static String str(List<String> pool, int index) {
        return index >= 0 && index < pool.size() ? pool.get(index) : null;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
        out.write((value >> 16) & 0xFF);
        out.write((value >> 24) & 0xFF);
    }
}
