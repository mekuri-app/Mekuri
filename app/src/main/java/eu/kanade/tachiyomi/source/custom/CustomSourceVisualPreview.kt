package eu.kanade.tachiyomi.source.custom

import org.jsoup.nodes.Document

/** Creates an inert, resource-free HTML snapshot for the selector editor's tap-to-pick preview. */
object CustomSourceVisualPreview {
    private const val ROOT_ID = "mekuri-selector-root"
    private val reservedIds = setOf(ROOT_ID, "MekuriSelector")
    private val removedElements = listOf(
        "script",
        "style",
        "link",
        "iframe",
        "frame",
        "frameset",
        "object",
        "embed",
        "applet",
        "form",
        "input",
        "button",
        "textarea",
        "select",
        "option",
        "meta",
        "base",
        "template",
        "noscript",
        "plaintext",
        "xmp",
        "svg",
        "math",
        "video",
        "audio",
        "source",
        "track",
        "canvas",
        "portal",
    ).joinToString(",")
    private val allowedAttributes = setOf("id", "class", "title", "alt", "aria-label", "role")

    fun render(document: Document): String {
        val safeDocument = document.clone()
        safeDocument.select(removedElements).remove()
        safeDocument.getAllElements().forEach { element ->
            val attributesToRemove = element.attributes().iterator().asSequence()
                .map { it.key }
                .filterNot { it in allowedAttributes }
                .toList()
            attributesToRemove.forEach { attribute -> element.removeAttr(attribute) }
            if (element.id() in reservedIds) element.removeAttr("id")
        }

        return buildString {
            appendLine("<!doctype html>")
            appendLine("<html><head><meta charset=\"utf-8\">")
            appendLine("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            appendLine("<meta http-equiv=\"Content-Security-Policy\" content=\"$CONTENT_SECURITY_POLICY\">")
            appendLine("<style>$PREVIEW_STYLE</style></head><body>")
            append("<main id=\"$ROOT_ID\">")
            append(safeDocument.body().html())
            appendLine("</main>")
            append("<script>")
            append(SELECTOR_SCRIPT)
            appendLine("</script></body></html>")
        }
    }

    private const val CONTENT_SECURITY_POLICY =
        "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'none'; " +
            "font-src 'none'; connect-src 'none'; media-src 'none'; object-src 'none'; " +
            "frame-src 'none'; form-action 'none'; base-uri 'none'"

    private const val PREVIEW_STYLE = """
        * { box-sizing: border-box; }
        body { margin: 0; padding: 12px; color: #171717; background: #fff; font: 16px sans-serif; }
        #mekuri-selector-root { overflow-wrap: anywhere; }
        #mekuri-selector-root img { max-width: 120px; max-height: 160px; }
        #mekuri-selector-root a { color: #6336a5; text-decoration: underline; }
        #mekuri-selector-root .mekuri-selected { outline: 3px solid #d60090 !important; background: #d6009022 !important; }
    """

    private const val SELECTOR_SCRIPT = """
        (function () {
          const root = document.getElementById("mekuri-selector-root");
          let selectedElement = null;
          const safeIdentifier = /^[A-Za-z_-][A-Za-z0-9_-]{0,63}$/;

          function selectorFor(element) {
            const segments = [];
            let current = element;
            while (current && current !== root && segments.length < 12) {
              const tag = current.tagName.toLowerCase();
              if (!/^[a-z][a-z0-9-]*$/.test(tag) || !current.parentElement) return "";
              const siblings = Array.from(current.parentElement.children)
                .filter(sibling => sibling.tagName === current.tagName);
              const index = siblings.indexOf(current) + 1;
              const classes = Array.from(current.classList)
                .filter(token => safeIdentifier.test(token))
                .slice(0, 2);
              segments.unshift(tag + classes.map(token => "." + token).join("") + ":nth-of-type(" + index + ")");
              current = current.parentElement;
            }
            if (current !== root) return "";
            return segments.join(" > ");
          }

          document.addEventListener("click", function (event) {
            const target = event.target instanceof Element ? event.target : null;
            const element = target && target.closest("*");
            if (!element || element === root || !root.contains(element)) return;
            event.preventDefault();
            event.stopPropagation();
            const selector = selectorFor(element);
            if (!selector || selector.length > 180) {
              window.MekuriSelector.onSelected("", element.tagName.toLowerCase(), "", 0);
              return;
            }
            if (selectedElement) selectedElement.classList.remove("mekuri-selected");
            selectedElement = element;
            selectedElement.classList.add("mekuri-selected");
            const text = (element.innerText || element.getAttribute("alt") || element.getAttribute("title") || "")
              .replace(/\s+/g, " ").slice(0, 120);
            const count = root.querySelectorAll(selector).length;
            window.MekuriSelector.onSelected(selector, element.tagName.toLowerCase(), text, count);
          }, true);
        })();
    """
}
