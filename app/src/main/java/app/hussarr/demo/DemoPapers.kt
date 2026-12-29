package app.hussarr.demo

import org.json.JSONObject
import java.time.LocalDate

/** Paperless-ngx with invented household papers. */
internal object DemoPapers {
    val HEADERS = mapOf("X-Version" to "3.6.3", "X-Api-Version" to "10")

    private const val INBOX = 1L
    private val senders by lazy {
        listOf(
            say("Example Energy", "Példa Energia"), say("Sample Insurance", "Minta Biztosító"), say("Demo Bank", "Demó Bank"),
            say("City Water Works", "Városi Vízművek"), say("Model Electronics", "Modell Elektronika"), say("Riverside School", "Folyóparti Iskola"),
        )
    }
    private val types by lazy { listOf(say("Invoice", "Számla"), say("Contract", "Szerződés"), say("Statement", "Kivonat"), say("Warranty", "Garancia"), say("Letter", "Levél")) }
    private val tags by lazy {
        listOf(say("Inbox", "Beérkezett") to "#e0a030", say("Home", "Otthon") to "#5b8def", say("Car", "Autó") to "#c25b5b", say("Family", "Család") to "#58a86b", say("Tax", "Adó") to "#9a6bc7")
    }

    private class Paper(
        val id: Long, var title: String, var sender: Int?, var type: Int?, var tags: List<Long>, var created: LocalDate, val pages: List<DemoPage>, var number: Long? = null,
    ) {
        /** What a search looks through. */
        val text get() = (listOf(title) + pages.flatMap { p -> listOf(p.sender, p.heading) + p.lines.map { it.first } }).joinToString("\n")
    }

    private class Kind(val title: String, val sender: Int, val type: Int, val tags: List<Long>, val lines: List<Pair<String, String>>, val pages: Int = 1)

    private val papers: MutableList<Paper> by lazy {
        val energy = listOf(say("Electricity", "Villamos energia") to "142.30", say("Network fee", "Rendszerhasználat") to "38.10", say("Total", "Összesen") to "180.40")
        val terms = List(9) { i -> "${i + 1}. " + say("This is an invented condition of the demo.", "Ez a demó egy kitalált feltétele.") to "" }
        val kinds = listOf(
            Kind(say("Electricity bill", "Villanyszámla"), 0, 0, listOf(INBOX, 2), energy),
            Kind(say("Home insurance policy", "Lakásbiztosítási kötvény"), 1, 1, listOf(2), terms, 3),
            Kind(say("Account statement", "Számlakivonat"), 2, 2, listOf(5), listOf(say("Opening balance", "Nyitó egyenleg") to "1 204.00", say("Income", "Jóváírás") to "2 350.00", say("Spending", "Terhelés") to "-1 871.55", say("Closing balance", "Záró egyenleg") to "1 682.45"), 2),
            Kind(say("Water bill", "Vízszámla"), 3, 0, listOf(2), listOf(say("Drinking water", "Ivóvíz") to "21.60", say("Sewage", "Csatornadíj") to "27.90", say("Total", "Összesen") to "49.50")),
            Kind(say("Washing machine warranty", "Mosógép garancialevél"), 4, 3, listOf(2), terms.take(5)),
            Kind(say("Car insurance renewal", "Autóbiztosítás megújítása"), 1, 4, listOf(INBOX, 3), terms.take(4)),
            Kind(say("School trip consent form", "Osztálykirándulás, szülői hozzájárulás"), 5, 4, listOf(4), terms.take(3)),
        )
        val today = LocalDate.now()
        (0 until 63).map { i ->
            val kind = kinds[i % kinds.size]
            val created = today.minusDays(i * 11L + 2)
            // Only what came lately still waits in the inbox.
            val tags = if (i < kinds.size) kind.tags else kind.tags - INBOX
            val pages = (1..kind.pages).map { n -> DemoPage(senders[kind.sender], if (n == 1) kind.title else "${kind.title} ($n)", kind.lines) }
            Paper(i + 1L, "${kind.title} ${created.year}/${created.monthValue}", kind.sender, kind.type, tags, created, pages, if (kind.type == 1) i + 1L else null)
        }.toMutableList()
    }

    /** The file itself is not looked at; a page with its title takes its place. */
    private fun add(call: DemoCall): String {
        val title = call.part("title") ?: say("New document", "Új dokumentum")
        val sender = (call.part("correspondent")?.toInt() ?: 1) - 1
        val page = DemoPage(senders[sender], title, listOf(say("Added in the demo", "A demóban hozzáadva") to ""))
        val tags = (call.parts("tags").map { it.toLong() } + INBOX).distinct()
        papers.add(0, Paper(papers.size + 1L, title, sender, (call.part("document_type")?.toInt() ?: 5) - 1, tags, LocalDate.now(), listOf(page)))
        return "\"demo-task\""
    }

    fun answer(call: DemoCall, media: DemoPictures?): Any {
        val parts = call.path.removePrefix("api/").trim('/').split('/')
        return when {
            parts == listOf("statistics") -> obj("documents_total" to papers.size, "documents_inbox" to papers.count { INBOX in it.tags })
            parts == listOf("correspondents") -> labels(senders.map { it to null })
            parts == listOf("document_types") -> labels(types.map { it to null })
            parts == listOf("tags") -> labels(tags)
            parts == listOf("ui_settings") -> obj("permissions" to arr(listOf("add_document", "change_document")))
            parts == listOf("documents", "post_document") -> add(call)
            parts == listOf("tasks") -> arr(listOf(obj("status" to "SUCCESS")))
            parts == listOf("documents") -> search(call)
            parts.size == 2 && call.method == "PATCH" -> papers.firstOrNull { "${it.id}" == parts[1] }?.let { change(it, call.json()) } ?: Unit
            parts.size == 3 -> {
                val paper = papers.firstOrNull { "${it.id}" == parts[1] }
                if (paper == null || media == null) Unit else if (parts[2] == "thumb") media.paper(paper.pages.first()) else media.pdf(paper.pages)
            }
            else -> Unit
        }
    }

    private fun change(p: Paper, o: JSONObject): JSONObject {
        fun id(name: String) = if (o.isNull(name)) null else o.optLong(name)
        if (o.has("title")) p.title = o.getString("title")
        if (o.has("correspondent")) p.sender = id("correspondent")?.let { it.toInt() - 1 }
        if (o.has("document_type")) p.type = id("document_type")?.let { it.toInt() - 1 }
        if (o.has("created")) p.created = LocalDate.parse(o.getString("created"))
        if (o.has("archive_serial_number")) p.number = id("archive_serial_number")
        o.optJSONArray("tags")?.let { a -> p.tags = (0 until a.length()).map(a::getLong) }
        return entry(p)
    }

    private fun entry(p: Paper) = obj(
        "id" to p.id, "title" to p.title, "correspondent" to p.sender?.plus(1), "document_type" to p.type?.plus(1), "tags" to arr(p.tags),
        "created" to p.created.toString(), "added" to "${p.created.plusDays(1)}T09:00:00Z", "page_count" to p.pages.size,
        "original_file_name" to "scan_${p.created}.pdf", "archive_serial_number" to p.number,
    )

    private fun search(call: DemoCall): JSONObject {
        fun id(name: String) = call.query(name)?.toLongOrNull()
        val words = call.query("text").orEmpty().split(' ').filter { it.isNotBlank() }
        val found = papers.filter { p ->
            words.all { p.text.contains(it, ignoreCase = true) } &&
                (call.query("is_in_inbox") != "true" || INBOX in p.tags) &&
                id("correspondent__id").let { it == null || it == p.sender?.plus(1L) } &&
                id("document_type__id").let { it == null || it == p.type?.plus(1L) } &&
                id("tags__id__all").let { it == null || it in p.tags }
        }.let { list -> if (call.query("ordering") == "title") list.sortedBy { it.title } else list }
        val size = id("page_size")?.toInt() ?: 25
        val page = id("page")?.toInt() ?: 1
        return obj(
            "count" to found.size, "next" to if (found.size > page * size) "next" else null,
            "results" to arr(
                found.drop((page - 1) * size).take(size).map(::entry),
            ),
        )
    }

    private fun labels(names: List<Pair<String, String?>>) =
        obj("count" to names.size, "results" to arr(names.mapIndexed { i, (name, color) -> obj("id" to i + 1, "name" to name, "color" to color) }))
}
