package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FormField
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提问的抽屉怎么走、交回去的表单（照 miyu-web `packages/asking/model.js` 在触屏上的路；交回去的形状照核心 `forms.rs` 的 `answers`）。
 * 表单照核心真实会发的写（q1、q1_other……）。
 */
class AskFlowTest {
    private fun field(name: String, type: String, title: String, desc: String, choices: List<String>?) =
        FormField(name, type, title, desc, choices, JSONObject())

    /** 一道单选（带推荐）、一道多选、一道没有选项的。 */
    private val three = AskQuestions.fromForm(
        listOf(
            field("q1", "string", "数据库", "用哪种数据库？🗄", listOf("SQLite (Recommended)", "PostgreSQL")),
            field("q1_other", "string", "数据库 (your own answer)", "用哪种数据库？🗄", null),
            field("q2", "array", "功能", "要哪些功能？", listOf("日志", "通知", "导出")),
            field("q2_other", "string", "功能 (your own answer)", "要哪些功能？", null),
            field("q3", "string", "名字", "给项目起个名字", null),
        ),
        null,
    )

    private fun one(multiple: Boolean) = AskQuestions.fromForm(
        listOf(
            field("q1", if (multiple) "array" else "string", "颜色", "选哪个颜色？🎨", listOf("红", "绿", "蓝")),
            field("q1_other", "string", "颜色 (your own answer)", "选哪个颜色？🎨", null),
        ),
        null,
    )

    @Test
    fun aSingleQuestionIsSubmittedByTappingAnOption() {
        val qs = one(multiple = false)
        val move = AskFlow.pick(qs, AskState.start(1), 1)
        assertTrue("一道单选题点一项就交", move.submit)
        assertEquals(mapOf("q1" to "绿"), AskFlow.content(qs, move.state))
        assertFalse("一道题没有「确认」页", AskFlow.hasReview(qs))
    }

    @Test
    fun multipleChoiceTogglesAndSubmitsWithTheButton() {
        val qs = one(multiple = true)
        var s = AskState.start(1)
        assertFalse("一项没勾时主按钮点不了", AskFlow.multiReady(qs, s))
        assertFalse(AskFlow.submitMulti(qs, s).submit)
        s = AskFlow.pick(qs, s, 2).state
        s = AskFlow.pick(qs, s, 0).state
        s = AskFlow.pick(qs, s, 2).state
        assertEquals(setOf(0), s.checked[0])
        s = AskFlow.pick(qs, s, 1).state
        assertTrue(AskFlow.multiReady(qs, s))
        val move = AskFlow.submitMulti(qs, s)
        assertTrue(move.submit)
        // 照选项的先后交，不照点的先后
        assertEquals(mapOf("q1" to listOf("红", "绿")), AskFlow.content(qs, move.state))
    }

    @Test
    fun otherAnswerReplacesTheChoiceAndCarriesChineseAndEmoji() {
        val qs = one(multiple = false)
        // 空的不算答了
        val empty = AskFlow.saveOther(qs, AskState.start(1), "   ")
        assertFalse(empty.submit)
        val move = AskFlow.saveOther(qs, empty.state, "  紫色，带一点粉🌸  ")
        assertTrue(move.submit)
        assertNull(move.state.choice[0])
        assertEquals(mapOf("q1_other" to "紫色，带一点粉🌸"), AskFlow.content(qs, move.state))
        assertEquals("紫色，带一点粉🌸", AskFlow.answerOf(qs, move.state, 0, "、"))
    }

    @Test
    fun multipleChoicePlusOtherGoTogether() {
        val qs = one(multiple = true)
        var s = AskFlow.pick(qs, AskState.start(1), 0).state
        val move = AskFlow.saveOther(qs, s, "还有黑色⚫")
        assertTrue(move.submit)
        s = move.state
        assertEquals(mapOf("q1" to listOf("红"), "q1_other" to "还有黑色⚫"), AskFlow.content(qs, s))
        assertEquals("红、还有黑色⚫", AskFlow.answerOf(qs, s, 0, "、"))
    }

    @Test
    fun notesGoIntoTheOtherFieldBecauseTheFormHasNoNotes() {
        val qs = one(multiple = false)
        var s = AskFlow.saveNote(AskState.start(1), "  以后可能要换成深色主题🌙 ")
        assertEquals("补充不跳题、不交", 0, s.tab)
        val move = AskFlow.pick(qs, s, 0)
        assertTrue(move.submit)
        s = move.state
        assertEquals(mapOf("q1" to "红", "q1_other" to "以后可能要换成深色主题🌙"), AskFlow.content(qs, s))
        // 其他答案和补充都有：其他答案在前，补充另起一行
        val both = AskFlow.saveNote(AskFlow.saveOther(qs, AskState.start(1), "紫").state, "要淡一点")
        assertEquals(mapOf("q1_other" to "紫\n要淡一点"), AskFlow.content(qs, both))
    }

    @Test
    fun threeQuestionsAdvanceToTheNextUnansweredAndThenReview() {
        val qs = three
        assertTrue(AskFlow.hasReview(qs))
        assertEquals("SQLite", qs[0].options[0].shown)
        assertTrue(qs[0].options[0].recommended)
        assertEquals("数据库", qs[0].label)
        var s = AskState.start(3)
        // 先跳到第 3 道答了，回来答第 1 道，会跳到没答的第 2 道
        s = AskFlow.goTo(qs, s, 2)
        s = AskFlow.saveOther(qs, s, "小米🙂").state
        assertEquals("答了第 3 道跳回第一道没答的", 0, s.tab)
        s = AskFlow.pick(qs, s, 0).state
        assertEquals(1, s.tab)
        s = AskFlow.pick(qs, s, 1).state
        assertEquals("还没交", 1, s.tab)
        val move = AskFlow.submitMulti(qs, s)
        assertFalse(move.submit)
        assertTrue("都答了到「确认」页", AskFlow.onReview(qs, move.state))
        val done = AskFlow.submitReview(move.state)
        assertTrue(done.submit)
        // 交的是原字（带 (Recommended)），没有选项的题自己写的放进 qN
        assertEquals(
            mapOf("q1" to "SQLite (Recommended)", "q2" to listOf("通知"), "q3" to "小米🙂"),
            AskFlow.content(qs, done.state),
        )
    }

    @Test
    fun skippedQuestionsAreLeftOutAndShowAsUnanswered() {
        val qs = three
        var s = AskFlow.pick(qs, AskState.start(3), 1).state
        s = AskFlow.goTo(qs, s, 3)
        assertTrue(AskFlow.onReview(qs, s))
        assertNull(AskFlow.answerOf(qs, s, 1, "、"))
        assertNull(AskFlow.answerOf(qs, s, 2, "、"))
        val move = AskFlow.submitReview(s)
        assertTrue("没答的也能交（miyu-web 的「提交」一直能点）", move.submit)
        assertEquals(mapOf("q1" to "PostgreSQL"), AskFlow.content(qs, move.state))
    }

    @Test
    fun pagingIsClampedAndAQuestionCanBeChangedAfterReview() {
        val qs = three
        var s = AskFlow.goTo(qs, AskState.start(3), -1)
        assertEquals(0, s.tab)
        s = AskFlow.goTo(qs, s, 9)
        assertEquals("最后一页是「确认」", 3, s.tab)
        s = AskFlow.goTo(qs, s, 0)
        s = AskFlow.pick(qs, s, 0).state
        s = AskFlow.goTo(qs, s, 0)
        s = AskFlow.pick(qs, s, 1).state
        assertEquals("改选一项，换掉原来的", 1, s.choice[0])
        // 单选的选了一项会清掉写过的其他答案
        val written = AskFlow.saveOther(qs, AskFlow.goTo(qs, s, 0), "MySQL").state
        assertEquals(null, written.choice[0])
        val back = AskFlow.pick(qs, AskFlow.goTo(qs, written, 0), 0).state
        assertEquals("", back.custom[0])
        assertEquals(mapOf("q1" to "SQLite (Recommended)"), AskFlow.content(qs, back))
    }

    @Test
    fun aQuestionWithoutOptionsTakesTextOnly() {
        val qs = AskQuestions.fromForm(listOf(field("q1", "string", "为什么？", "为什么？", null)), null)
        assertNull(qs[0].other)
        assertEquals("没有题头时短名是问题", "为什么？", qs[0].label)
        assertEquals("", qs[0].header)
        val move = AskFlow.saveOther(qs, AskState.start(1), "因为🙂")
        assertTrue(move.submit)
        assertEquals(mapOf("q1" to "因为🙂"), AskFlow.content(qs, move.state))
    }
}
