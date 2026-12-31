package dev.kinbridge.ui.screens.almanac.pages

import dev.kinbridge.ui.DiaryPage
import dev.kinbridge.ui.Fixtures
import dev.kinbridge.ui.Fixtures.now
import dev.kinbridge.ui.Fixtures.zone
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.Letter
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.Paper
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.ShelfState
import dev.kinbridge.ui.WindowNote
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class LeavesTest {
    private val state = Fixtures.read("creations", "outing", "explore", "memes", "diary", "letters", "dreams", "window-notes", "traits", "home")
    private fun at(text: String) = Instant.parse(text).toEpochMilli()
    private fun letter(id: String, sealed: Boolean) = Leaf.Posted(Letter(Ref(id), false, null, now, if (sealed) now + 9 * 86_400_000L else null, if (sealed) null else now, null))
    private fun note(id: String) = Leaf.Noted(WindowNote(Ref(id), "一句话", now))

    @Test fun theLatestLiesFirstAndCollectionsAreOneSheet() {
        val all = state.leaves(null, now)
        val dated = all.filterNot { it is Leaf.StickerSheet }.map { it.at ?: 0L }
        assertEquals(dated.sortedDescending(), dated)
        assertEquals("one sheet, after the newest few", 4, all.indexOfFirst { it is Leaf.StickerSheet })
        assertEquals(1, all.count { it is Leaf.Herself })
        assertTrue("each has a place of its own", all.map { it.key }.toSet().size == all.size)
        assertTrue(all.none { it is Leaf.OneSticker || it is Leaf.OfHer || it is Leaf.Guessed })
    }

    @Test fun everyKindHasItsShelf() {
        for (kind in PageKind.entries) {
            val lying = state.leaves(kind, now)
            assertTrue("$kind", lying.isNotEmpty())
            assertTrue("$kind", lying.all { it.kind == kind && !it.isCollection })
        }
        assertEquals("what she thinks and what she guesses", state.shelf.traits.size + state.shelf.hunches.size, state.leaves(PageKind.TRAIT, now).size)
    }

    @Test fun asleepTheComputerStillShowsWhatIsThere() {
        val glimpse = KinUiState(shelf = ShelfState(glimpse = persistentListOf(Paper(Ref("a"), PageKind.DREAM, "玻璃温室", null, now), Paper(Ref("b"), PageKind.LETTER, null, null, now))))
        assertEquals(listOf("玻璃温室", "时光信"), glimpse.leaves(null, now).map { it.title(now, zone) })
        assertEquals(1, glimpse.leaves(PageKind.DREAM, now).size)
        assertTrue(glimpse.leaves(PageKind.DIARY, now).isEmpty())
        val later = Paper(Ref("c"), PageKind.LETTER, null, null, now + 5 * 86_400_000L)
        val more = KinUiState(shelf = ShelfState(glimpse = persistentListOf(later, Paper(Ref("d"), PageKind.NOTE, null, null, now))))
        val letter = more.leaves(null, now).single()
        assertEquals("a note without its words says nothing, and a letter that waits says all it has to say", "还有 5 天", letter.title(now, zone))
        assertEquals("it stays in its place once the computer is awake", letter("c", sealed = true).key, letter.key)
    }

    @Test fun narrowPapersPairUpAndLeaveNoHole() {
        val a = letter("a", true); val b = letter("b", true); val c = letter("c", true)
        fun rows(vararg leaves: Leaf) = rowsOf(leaves.toList()).map { row -> row.leaves.joinToString("+") { it.key.substringAfter('/') } }
        assertEquals(listOf("a+b", "n"), rows(a, note("n"), b))
        assertEquals("the last one takes the whole width", listOf("a+b", "n", "c"), rows(a, note("n"), b, c))
        assertEquals(listOf("n", "a"), rows(note("n"), a))
        assertTrue(rowsOf(emptyList()).isEmpty())
    }

    @Test fun nightsBelongToTheEveningTheyBeganOn() {
        assertEquals("今夜", nightSays(at("2026-12-30T13:00:00Z"), at("2026-12-30T14:00:00Z"), zone))
        assertEquals("before dawn it is still last night", "昨夜", nightSays(at("2026-12-29T19:40:00Z"), now, zone))
        assertEquals("昨夜", nightSays(at("2026-12-29T15:31:00Z"), now, zone))
        val dream = state.leaves(PageKind.DREAM, now).single()
        assertEquals("昨夜 23:31", dream.headSays(now, zone))
    }

    @Test fun theSunAndTheClockAgree() {
        assertEquals(121.5, longitudeFor(121.5, 8 * 3600), 0.0)
        assertEquals("the phone is far from home", 120.0, longitudeFor(-123.1, 8 * 3600), 0.0)
        assertEquals(120.0, longitudeFor(null, 8 * 3600), 0.0)
        assertEquals("on both sides of the date line", -176.0, longitudeFor(-176.0, 12 * 3600), 0.0)
    }

    @Test fun theFirstThoughtIsTheName() {
        assertEquals("梦见一间漂浮在湖面上的玻璃温室", opening("梦见一间漂浮在湖面上的玻璃温室，风吹进来时满屋蒲公英顺着温度曲线排成星座图。"))
        assertEquals("短短一句", opening("短短一句。后面还有很多很多很多。"))
        assertEquals(24, opening("一".repeat(60)).length)
    }

    @Test fun marksOfAProgramAreNotReadOut() {
        assertEquals("先看 光 再看 影子", plain("# 先看 **光**\n再看 [影子](https://a.example/b) https://b.example/c"))
        assertEquals(listOf("第一段", "一件\n两件"), paragraphs("## 第一段\n\n- 一件\n- 两件\n"))
        assertEquals(listOf(Seen("https://a.example/b", "影子"), Seen("https://b.example/c?d=1", "b.example")), seenIn("[影子](https://a.example/b)，还有 https://b.example/c?d=1 https://a.example/b"))
        assertTrue(seenIn("没有去过哪里").isEmpty())
    }

    @Test fun eachPageKnowsItsDayAndWhatToSayAboutIt() {
        val diary = state.leaves(PageKind.DIARY, now).first() as Leaf.FromDiary
        assertEquals(LocalDate.of(2026, 12, 30), diary.day(zone))
        assertEquals("我看了你写的「风起之前的白桦林」。", diary.talkAbout(now, zone))
        assertNull("what is sealed has no day to go to", letter("a", true).day(zone))
        assertFalse(letter("a", false).isSealed)
        val dream = state.leaves(PageKind.DREAM, now).single()
        assertEquals("你昨夜梦见「一间漂浮在湖面上的玻璃温室」，后来呢？", dream.talkAbout(now, zone))
        assertEquals("一页没有名字的日记", Leaf.FromDiary(DiaryPage(Ref("d"), null, "一页没有名字的日记。写到这里。", now, persistentListOf())).title(now, zone))
    }

    @Test fun nothingOnTheShelfIsForAMachine() {
        val machine = Regex("""\d{4}-\d\d-\d\d|T\d\d:|_|[{}\[\]]|null|undefined|\d{10,}""")
        for (kind in listOf<PageKind?>(null) + PageKind.entries) for (leaf in state.leaves(kind, now)) {
            for (said in listOfNotNull(leaf.whenSays(now, zone), leaf.headSays(now, zone), leaf.title(now, zone), leaf.talkAbout(now, zone))) {
                assertFalse("${leaf.key}: $said", machine.containsMatchIn(said))
                assertTrue(leaf.key, said.isNotBlank())
            }
        }
    }

    @Test fun theSamePageHasTheSamePicture() {
        val one = Dice("drm_01"); val other = Dice("drm_01")
        assertEquals(List(5) { one.roll() }, List(5) { other.roll() })
        assertTrue(Dice("").roll() in 0f..1f)
        assertEquals("as in the browser", ("a".first().code + 7L * 31) % 2147483647L, Dice.seedOf("a"))
    }
}
