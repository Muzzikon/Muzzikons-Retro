import code.name.monkey.retromusic.personal.SearchIndex.Track
import code.name.monkey.retromusic.personal.SearchIndex.Query
import code.name.monkey.retromusic.personal.Credits
import code.name.monkey.retromusic.personal.FolderRules

import code.name.monkey.retromusic.personal.LibraryDiff
import code.name.monkey.retromusic.personal.SearchIndex.Part

import code.name.monkey.retromusic.personal.EmbeddedId3

private fun checkEmbeddedTags() {
    val file = java.io.File.createTempFile("retro-id3", ".mp3")
    try {
        for (version in 3..4) {
            fun size(n: Int) = if (version == 4) byteArrayOf(0,0,(n/128).toByte(),(n%128).toByte())
                else byteArrayOf(0,0,0,n.toByte())
            fun frame(key: String, data: ByteArray) =
                key.toByteArray() + size(data.size) + byteArrayOf(0,0) + data
            val image = ByteArray(160) { 42 }
            val body = frame("APIC", byteArrayOf(0,0,3,0) + image) +
                frame("TALB",byteArrayOf(0) + "5K EP".toByteArray())
            val header = "ID3".toByteArray() + byteArrayOf(version.toByte(),0,0,0,0,1,(body.size-128).toByte())
            file.writeBytes(header + body)
            check(EmbeddedId3.tags(file.path)["TALB"] == "5K EP")
            check(EmbeddedId3.cover(file.path).contentEquals(image))
            file.writeBytes(header)
            check(EmbeddedId3.tags(file.path).isEmpty())
        }
    } finally {
        file.delete()
    }
}

fun main() {
    checkEmbeddedTags()
    val mix = Track("Ray Volpe", "Wet Napkin (Chime & Ace Aura Remix)", "Ignored", "Various")
    check(mix.titleRank(Query("napkin wet")) == 2)
    check(mix.titleRank(Query("ray")) == -1)
    check(mix.part(Query("napkin"), false) == null)
    check(mix.part(Query("Ray Volpe"), false) == Part.OTHER_MIX)
    check(mix.part(Query("Chime"), true) == Part.REMIX)
    check(Track("Virtual Riot","Riot","","").part(Query("RIOT"),false) == Part.PARTIAL)
    check(Track("RIOT","x","","").part(Query("riot"),true) == Part.SOLO)
    check(Track("Myro & Oliverse","x","","").part(Query("myro"),true) == Part.JOINT)
    check(Track("A","x (feat. B)","","").part(Query("B"),true) == Part.GUEST)
    val rows = LibraryDiff.parse("Artist\tTitle\nOliverse & Myro — Track\nMyro & Oliverse - Track\nRIOT - New\nRay Volpe - Wet Napkin (Algo Remix)\ninvalid")
    check(rows.rows.size == 3 && rows.skipped == 1)
    val local = LibraryDiff.parse("Myro; Oliverse\tTrack\nVirtual Riot - New\nRay Volpe - Wet Napkin (Chime & Ace Aura Remix)")
    val diff = LibraryDiff.compare(rows.rows, local.rows, rows.rows.take(1))
    check(diff.found == 1 && diff.review.single().artist == "RIOT")
    check(diff.candidates[diff.review.single().song] == setOf("Virtual Riot"))
    check(diff.missing.single().title.endsWith("(Algo Remix)") && diff.added == diff.missing)
    check(LibraryDiff.compare(rows.rows,local.rows,rows.rows).added.isEmpty())
    check(LibraryDiff.parse("#EXTM3U\n#EXTINF:1,Hi I'm Ghost - Song\nhttps://example.com").rows.single().title == "Song")
    check(runCatching { LibraryDiff.parse("https://example.com") }.isFailure)
    check(Credits.topNames("Ray Volpe","Wet Napkin (Algo Remix)") == listOf("Algo"))
    check(Credits.topNames("Ray Volpe","Title","Chime & Ace Aura") == listOf("Chime","Ace Aura"))
    check(Credits.topNames("Hi I\'m Ghost feat. Guest","Song") == listOf("Hi I\'m Ghost"))
    check(Credits.topNames("Dodge & Fuski","Song (feat. Guest)",guests=true) == listOf("Dodge & Fuski","Guest"))
    check(Credits.topNames("Excision & Space Laces","True Killers (Hi I’m Ghost’s “Mean Girls” Flip)") == listOf("Hi I’m Ghost"))
    val first = LibraryDiff.parse("RIOT - New\nTwine - 5K")
    val next = LibraryDiff.parse("Twine - 5K\nRIOT - Latest")
    check(LibraryDiff.merge(next,first).rows.map { it.title } == listOf("5K","Latest","New"))
    check(LibraryDiff.merge(first,first) == first)
    check(runCatching { LibraryDiff.merge(rows,first) }.isFailure)
    val library = List(6500) { LibraryDiff.Row("Artist $it", "Track $it") }
    val begin = System.nanoTime()
    check(LibraryDiff.compare(library,library,null).found == 6500)
    println("6500 rows compared in ${(System.nanoTime()-begin)/1000000} ms")
    val samples = mapOf(
        "Oliverse & Myro" to 2, "Dodge & Fuski" to 1,
        "Dodge & Fuski x 12th Planet" to 2, "Chime, Franky Nuts & Oliverse" to 3,
        "Camo & Krooked x Dodge & Fuski x Myro x Oliverse" to 4,
        "Hi I'm Ghost; Hi I'm Ghost" to 1, "Earth, Wind & Fire" to 1,
        "Code: Pandorum & Hi I'm Ghost" to 2, "Dodge & Fuski; Oliverse; Myro" to 3)
    samples.forEach { (text, count) -> check(Credits.names(text).size == count) { text } }
    check(Credits.id("RIOT") != Credits.id("Virtual Riot"))
    check(Credits.id("SLUGZ") != Credits.id("SNAILS"))
    check(Credits.id("Snails") == Credits.id("SNAILS"))
    check(Credits.id("Code:Pandorum") == Credits.id("Code: Pandorum"))
    val roles = Credits.roles("Ray Volpe", "Wet Napkin (Chime & Ace Aura Remix)")
    check(roles["Chime"] == Credits.Role.REMIX && roles["Ace Aura"] == Credits.Role.REMIX)
    check(Credits.roles("Alpha feat. Beta", "Song")["Beta"] == Credits.Role.GUEST)
    check(Credits.roles("Oliverse & Myro", "Song")["Myro"] == Credits.Role.JOINT)
    val (sql,args) = FolderRules.query(listOf("+/A_B","=/B","-/A_B/[C]"))
    check(args.toList() == listOf("/A_B/*","/B/*","/B/*/*","/A_B/[[]C]/*"))
    check(sql.count { it == '?' } == args.size)
    val robert = Track("Samplifire & TYNAN", "robert", "Example EP", "")
    for (q in listOf("TYNAN & Samplifire - Robert","Samplifire TYNAN Robert","Robert Tynan",
        "robert samplifire", "tynan - robert", "  [Robert)  TYNAN!!!", "Tynan EP Example")) {
        check(robert.rank(Query(q), false) >= 0) { q }
    }
    for (q in listOf("Robret", "TYNNA", " _-()", " ")) check(robert.rank(Query(q), false) == -1)
    val riot = listOf(
        Track("RIOT","Song","",""),
        Track("Other & RIOT","Song","",""),
        Track("Other","Song (RIOT Remix)","",""),
        Track("Other","Song (feat. RIOT)","",""),
        Track("Virtual Riot","Song","",""),
        Track("Other","Riot","",""),
        Track("Other","Song","Riot",""))
    check(riot.map { it.rank(Query("riot"),false) } == listOf(0,1,2,2,3,4,5))
    check(riot.map { it.rank(Query("RIOT"),true) } == listOf(0,1,2,2,-1,-1,-1))
    check(Track("SLUGZ","Song","","").rank(Query("Snails"),true) == -1)
    check(Track("heRobust","Song","","").rank(Query("HEROBUST"),true) == 0)
    check(Track("Code:Pandorum","Song","","").rank(Query("Code Pandorum"),true) == 0)
    check(Track("Dodge & Fuski","Song","","").rank(Query("Dodge"),true) == -1)
    check(Track("Hi I'm Ghost","Song","","").rank(Query("hi i’m ghost"),true) == 0)
    check(Track("Ray Volpe","Wet Napkin (Chime & Ace Aura Remix)","","")
        .rank(Query("Ace Aura"),true) == 2)
    check(Track("Zedd", "Clarity (Virtual Riot 'Really Sad' Remix)", "", "")
        .rank(Query("Virtual Riot"), true) == 2)
    check(Track("Zedd", "Clarity (Virtual Riot 'Really Sad' Remix)", "", "")
        .rank(Query("RIOT"), true) == -1)
    check(Track("Ray Volpe","Wet Napkin (Algo Remix)", "", "", "Chime; Ace Aura")
        .rank(Query("Ace Aura"),true) == 2)
    check(Track("Ray Volpe","Wet Napkin (Algo Remix)", "", "", "Chime; Ace Aura")
        .rank(Query("Algo"),true) == -1)
    val start = System.nanoTime()
    repeat(6500) { Credits.roles("Dodge & Fuski x Myro", "Test (Chime & Ace Aura Remix)") }
    println("PASS, 6500 credits in ${(System.nanoTime()-start)/1000000} ms")
}
