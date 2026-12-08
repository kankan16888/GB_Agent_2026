// spike/src/main/java/com/cdagent/spike/template/HtmlTemplateFiller.java
package com.cdagent.spike.template;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.List;
import java.util.Map;

public final class HtmlTemplateFiller {

    public String fill(String template, List<Map<String, String>> rows) {
        Document doc = Jsoup.parseBodyFragment(template);
        Element repeat = doc.selectFirst("[data-repeat=row]");
        if (repeat == null) {
            return doc.body().html();
        }
        Element parent = repeat.parent();
        int index = repeat.elementSiblingIndex();
        repeat.remove();

        for (Map<String, String> row : rows) {
            Element clone = repeat.clone();
            clone.removeAttr("data-repeat");
            for (var entry : row.entrySet()) {
                clone.html(clone.html().replace("{{" + entry.getKey() + "}}", escape(entry.getValue())));
            }
            parent.insertChildren(index++, List.of(clone));
        }
        return doc.body().html();
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
