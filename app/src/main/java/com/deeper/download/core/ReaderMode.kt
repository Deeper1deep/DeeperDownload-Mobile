package com.deeper.download.core

import org.json.JSONObject
import org.json.JSONTokener

/** An article lifted out of a page. [contentHtml] only ever holds the tags [READER_EXTRACT_JS] allows. */
data class ReaderArticle(
    val title: String,
    val byline: String,
    val contentHtml: String,
    val lang: String,
    val rtl: Boolean,
    val textLength: Int,
)

enum class ReaderTheme(val id: String, val background: String, val text: String, val link: String, val muted: String) {
    LIGHT("light", "#ffffff", "#1c1c1e", "#0b57d0", "#5f6368"),
    SEPIA("sepia", "#f4ecd8", "#433422", "#8a4b08", "#7a6a53"),
    DARK("dark", "#1e1f22", "#e3e3e3", "#8ab4f8", "#9aa0a6"),
    BLACK("black", "#000000", "#d8d8d8", "#8ab4f8", "#80868b"),
}

const val READER_MIN_FONT = 70
const val READER_MAX_FONT = 220
const val READER_MIN_SPACING = 1.2f
const val READER_MAX_SPACING = 2.4f

data class ReaderPrefs(
    val fontPercent: Int = 100,
    val lineSpacing: Float = 1.6f,
    val theme: ReaderTheme = ReaderTheme.LIGHT,
    val serif: Boolean = false,
) {
    fun clamped() = copy(
        fontPercent = fontPercent.coerceIn(READER_MIN_FONT, READER_MAX_FONT),
        lineSpacing = lineSpacing.coerceIn(READER_MIN_SPACING, READER_MAX_SPACING),
    )
}

fun readerThemeById(id: String?): ReaderTheme = ReaderTheme.entries.firstOrNull { it.id == id } ?: ReaderTheme.LIGHT

/** True when most letters in [text] are from a right-to-left script (Arabic, Hebrew, Syriac, Thaana, ...). */
fun isRtlText(text: String): Boolean {
    var rtl = 0
    var ltr = 0
    for (ch in text) {
        if (!ch.isLetter()) continue
        val cp = ch.code
        if (cp in 0x0590..0x08FF || cp in 0xFB1D..0xFDFF || cp in 0xFE70..0xFEFF) rtl++ else ltr++
    }
    return rtl > ltr
}

private val RTL_LANGS = setOf("ar", "he", "fa", "ur", "ps", "sd", "ug", "yi", "dv")

/** Direction for a page: its own `lang`/`dir` says, and the text itself decides when they say nothing. */
fun readerIsRtl(lang: String?, dirAttr: String?, sampleText: String): Boolean {
    when (dirAttr?.lowercase()) {
        "rtl" -> return true
        "ltr" -> return false
    }
    val code = lang?.lowercase()?.substringBefore('-')?.substringBefore('_')
    if (code != null && code.isNotEmpty() && code in RTL_LANGS) return true
    return isRtlText(sampleText)
}

/**
 * Reads what [READER_EXTRACT_JS] returned through `evaluateJavascript` (a JSON string holding a JSON
 * object, or `null`). Returns null when there is no readable article.
 */
fun parseReaderResult(raw: String?): ReaderArticle? {
    if (raw.isNullOrBlank() || raw == "null") return null
    return try {
        val value = JSONTokener(raw).nextValue()
        val obj = when (value) {
            is String -> JSONObject(value)
            is JSONObject -> value
            else -> return null
        }
        val html = obj.optString("html")
        val len = obj.optInt("textLength", 0)
        if (html.isBlank() || len < READER_MIN_TEXT) return null
        val sample = obj.optString("sample")
        ReaderArticle(
            title = obj.optString("title"),
            byline = obj.optString("byline"),
            contentHtml = html,
            lang = obj.optString("lang"),
            rtl = readerIsRtl(obj.optString("lang"), obj.optString("dir"), sample),
            textLength = len,
        )
    } catch (e: Exception) {
        null
    }
}

const val READER_MIN_TEXT = 200

internal fun escapeHtml(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/**
 * The reader page: one self-contained HTML document. Scripts, frames and forms are not allowed by the
 * page's own content-security policy, so even a page that slipped something through cannot run it.
 */
fun buildReaderHtml(article: ReaderArticle, prefs: ReaderPrefs, sourceUrl: String = ""): String {
    val p = prefs.clamped()
    val t = p.theme
    val dir = if (article.rtl) "rtl" else "ltr"
    val family = if (p.serif) "Georgia, 'Noto Serif', serif" else "'Noto Sans', 'Noto Naskh Arabic', Roboto, sans-serif"
    val lang = article.lang.ifBlank { if (article.rtl) "ar" else "en" }
    val byline = if (article.byline.isBlank()) "" else "<p class=\"by\">${escapeHtml(article.byline)}</p>"
    val host = sourceUrl.substringAfter("://", sourceUrl).substringBefore('/').removePrefix("www.")
    val source = if (host.isBlank()) "" else "<p class=\"by\">${escapeHtml(host)}</p>"
    return """<!doctype html>
<html lang="${escapeHtml(lang)}" dir="$dir"><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https: http: data:; style-src 'unsafe-inline'">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
html{background:${t.background};color-scheme:${if (t == ReaderTheme.LIGHT || t == ReaderTheme.SEPIA) "light" else "dark"}}
body{margin:0;padding:20px 18px 64px;background:${t.background};color:${t.text};font-family:$family;font-size:${p.fontPercent}%;line-height:${p.lineSpacing};max-width:42em;margin-inline:auto;overflow-wrap:break-word;text-align:start}
h1{font-size:1.5em;line-height:1.3;margin:0 0 .4em}h2{font-size:1.3em}h3{font-size:1.15em}
.by{color:${t.muted};font-size:.85em;margin:.1em 0}
a{color:${t.link}}img,video{max-width:100%;height:auto;border-radius:6px}
figure{margin:1em 0}figcaption{color:${t.muted};font-size:.85em}
blockquote{margin:1em 0;padding-inline-start:1em;border-inline-start:3px solid ${t.muted}}
pre{overflow:auto;direction:ltr;text-align:left;background:rgba(127,127,127,.15);padding:10px;border-radius:6px}
code{direction:ltr;unicode-bidi:embed}table{border-collapse:collapse;max-width:100%;display:block;overflow:auto}td,th{border:1px solid ${t.muted};padding:4px 8px}
</style></head><body><article><h1>${escapeHtml(article.title)}</h1>$byline$source$ARTICLE_START${article.contentHtml}$ARTICLE_END</article></body></html>"""
}

private const val ARTICLE_START = "<div class=\"content\">"
private const val ARTICLE_END = "</div>"

/**
 * Runs inside the page (`evaluateJavascript`) and returns a JSON string, or null when no article was found.
 * It does not change the page: it reads the DOM and builds new HTML text from an allow-list of tags and
 * attributes (text, links with an absolute http(s) address, images with an absolute http(s) source).
 */
const val READER_EXTRACT_JS = """(function(){
try{
var d=document;
var DROP='script,style,noscript,template,nav,aside,footer,form,iframe,object,embed,svg,canvas,button,input,select,textarea,dialog,audio,video,[role=navigation],[role=banner],[role=complementary],[role=search],[aria-hidden=true],[hidden]';
var NOISE=/(^|[\s_-])(ad|ads|advert|advertisement|sponsor|sponsored|promo|related|recommend|share|sharing|social|comment|comments|newsletter|subscribe|popup|modal|cookie|breadcrumb|sidebar|widget|toolbar|menu)([\s_-]|${'$'})/i;
function txt(e){return (e.textContent||'').replace(/\s+/g,' ').trim();}
function noisy(e){var s=(e.className&&e.className.baseVal===undefined?e.className:'')+' '+(e.id||'');return NOISE.test(s);}
var cands=d.querySelectorAll('article,main,[role=main],[itemprop=articleBody],.post-content,.entry-content,.article-body,.article-content,#content,#main');
var best=null,bestLen=0;
for(var i=0;i<cands.length;i++){var l=txt(cands[i]).length;if(l>bestLen){bestLen=l;best=cands[i];}}
if(!best||bestLen<600){
 var scores=new Map(),ps=d.querySelectorAll('p');
 for(var j=0;j<ps.length;j++){var p=ps[j],t=txt(p);if(t.length<60)continue;
  var sc=1+(t.split(/[,،]/).length-1)+Math.min(Math.floor(t.length/100),3);
  var par=p.parentElement;if(par){scores.set(par,(scores.get(par)||0)+sc);var g=par.parentElement;if(g)scores.set(g,(scores.get(g)||0)+sc/2);}}
 var top=0;scores.forEach(function(v,k){if(v>top&&k!==d.body&&k!==d.documentElement){top=v;best=k;}});
}
if(!best)best=d.body;
if(!best)return null;
var ALLOW={P:1,H1:1,H2:1,H3:1,H4:1,H5:1,H6:1,UL:1,OL:1,LI:1,BLOCKQUOTE:1,PRE:1,CODE:1,FIGURE:1,FIGCAPTION:1,A:1,STRONG:1,B:1,EM:1,I:1,BR:1,IMG:1,TABLE:1,THEAD:1,TBODY:1,TR:1,TD:1,TH:1,SUP:1,SUB:1,HR:1};
function esc(s){return s.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');}
function abs(u){try{var x=new URL(u,d.baseURI);return (x.protocol==='http:'||x.protocol==='https:')?x.href:'';}catch(e){return '';}}
var total=0,sample='';
function walk(n){
 var out='';
 for(var c=n.firstChild;c;c=c.nextSibling){
  if(c.nodeType===3){var s=c.nodeValue.replace(/\s+/g,' ');if(s.trim()){total+=s.length;if(sample.length<600)sample+=s;}out+=esc(s);continue;}
  if(c.nodeType!==1)continue;
  if(c.matches(DROP)||noisy(c))continue;
  var tag=c.tagName;
  if(tag==='IMG'){var src=abs(c.currentSrc||c.getAttribute('src')||c.getAttribute('data-src')||'');if(src&&(c.naturalWidth===0||c.naturalWidth>80))out+='<img src="'+esc(src)+'" alt="'+esc(c.getAttribute('alt')||'')+'">';continue;}
  if(tag==='BR'||tag==='HR'){out+='<'+tag.toLowerCase()+'>';continue;}
  if(/^(DIV|UL|OL|SECTION|TABLE)$/.test(tag)){var tl=txt(c).length;if(tl>0){var ll=0,as=c.querySelectorAll('a');for(var k=0;k<as.length;k++)ll+=txt(as[k]).length;if(tl<400&&ll/tl>0.6)continue;}}
  var inner=walk(c);
  if(!ALLOW[tag]){out+=inner;continue;}
  var lt=tag.toLowerCase();
  if(tag==='A'){var h=abs(c.getAttribute('href')||'');out+=h?'<a href="'+esc(h)+'">'+inner+'</a>':inner;continue;}
  if((tag==='P'||/^H[1-6]$/.test(tag)||tag==='LI')&&!inner.trim())continue;
  out+='<'+lt+'>'+inner+'</'+lt+'>';
 }
 return out;
}
var html=walk(best);
function meta(n){var m=d.querySelector('meta[property="'+n+'"],meta[name="'+n+'"]');return m?(m.getAttribute('content')||'').trim():'';}
var h1=d.querySelector('h1');
var title=meta('og:title')||(h1?txt(h1):'')||d.title||'';
var by=meta('author')||meta('article:author')||'';
if(total<200)return null;
return JSON.stringify({title:title,byline:by,html:html,lang:d.documentElement.lang||'',dir:d.documentElement.dir||(d.body&&d.body.dir)||'',sample:sample,textLength:total});
}catch(e){return null;}
})()"""
