package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 题目从 ask_user 那一步的参数补（选项的说明、文字画、题头），答完以后的记录照核心写给模型的结果一道一道认回去
 * （结果的格式照 lm2-core `resources/software/basesystem/ask_user/`），倒计时照配置的等多久。
 */
class AskRecordsTest {
    private val raw = json(
        """{"questions":[
          {"question":"用哪种数据库？🗄","header":"数据库","multiSelect":false,"options":[
            {"label":"SQLite (Recommended)","description":"单文件，不用另装服务"},
            {"label":"PostgreSQL","description":"要另装服务","preview":"docker run -d postgres:17\npsql -h localhost"}]},
          {"question":"要哪些功能？","header":"功能","multiSelect":true,"options":[{"label":"日志"},{"label":"通知"}]},
          {"question":"为什么？\n说说原因","multiSelect":false}]}""",
    )

    @Test
    fun descriptionsAndPreviewsComeFromTheStepArguments() {
        val asked = AskQuestions.fromRawInput(raw)!!
        assertEquals(3, asked.size)
        assertEquals("数据库", asked[0].header)
        assertNull(asked[2].header)
        assertTrue(asked[1].multiple)
        // 旧会话里 ask_user 那一步的参数（核心 027f0ce 起没有提问了，表单那一半去掉，AL-3c）：选项的说明、文字画原样
        assertEquals("单文件，不用另装服务", asked[0].options[0].description)
        assertEquals("docker run -d postgres:17\npsql -h localhost", asked[0].options[1].preview)
        assertEquals("SQLite (Recommended)", asked[0].options[0].label)
        assertNull(AskQuestions.fromRawInput(json("""{"questions":[]}""")))
        assertNull(AskQuestions.fromRawInput(null))
    }

    @Test
    fun recommendedMarksAreRecognisedInBothLanguages() {
        assertEquals("红" to true, AskQuestions.recommended("红（推荐）"))
        assertEquals("Blue" to true, AskQuestions.recommended("Blue (recommended)"))
        assertEquals("推荐算法" to false, AskQuestions.recommended("推荐算法"))
        assertEquals("(Recommended)" to false, AskQuestions.recommended("(Recommended)"))
    }

    @Test
    fun answersAreReadBackQuestionByQuestion() {
        val asked = AskQuestions.fromRawInput(raw)!!
        val output = "\"用哪种数据库？🗄\" = SQLite (Recommended), 以后可能换成 PostgreSQL\n" +
            "\"要哪些功能？\" = (no answer)\n" +
            "\"为什么？\n说说原因\" = 因为快🚀\n第二行 (note: 补一句)\n" +
            "Go on with these answers in mind.\n"
        val rows = AskRecords.rows(asked, output)
        assertEquals(
            listOf(
                // 有短名（header）的也是问题的原文（2026-12-07 项目主人：答完以后要看得到问题），多行的问题、回答照原样
                AskRow("用哪种数据库？🗄", "SQLite, 以后可能换成 PostgreSQL", null),
                AskRow("要哪些功能？", null, null),
                AskRow("为什么？\n说说原因", "因为快🚀\n第二行", "补一句"),
            ),
            rows,
        )
        // 没有参数的照每一行认
        val loose = AskRecords.rows(null, "\"颜色？\" = 红\n\"名字？\" = (no answer)\nGo on with these answers in mind.\n")
        assertEquals(listOf(AskRow("颜色？", "红", null), AskRow("名字？", null, null)), loose)
    }

    @Test
    fun recordsShowTheQuestionNotTheHeader() {
        val asked = AskQuestions.fromRawInput(raw)!!
        // 两问：有短名的、多行回答带补充的；一问没答
        val output = "\"用哪种数据库？🗄\" = 自己写的第一行\n第二行😀 (note: 先用着)\n" +
            "\"要哪些功能？\" = (no answer)\n" +
            "\"为什么？\n说说原因\" = 快\n" +
            "Go on with these answers in mind.\n"
        val rows = AskRecords.rows(asked, output)
        assertEquals(listOf("用哪种数据库？🗄", "要哪些功能？", "为什么？\n说说原因"), rows.map { it.question })
        assertTrue("短名不进记录", rows.none { it.question == "数据库" || it.question == "功能" })
        assertEquals("自己写的第一行\n第二行😀", rows[0].answer)
        assertEquals("先用着", rows[0].note)
        assertNull("没答的", rows[1].answer)
        assertEquals("快", rows[2].answer)
        // 只问一问的
        val one = AskRecords.rows(asked.take(1), "\"用哪种数据库？🗄\" = PostgreSQL\nGo on with these answers in mind.\n")
        assertEquals(listOf(AskRow("用哪种数据库？🗄", "PostgreSQL", null)), one)
    }

    @Test
    fun theRecordFollowsTheStepStatus() {
        val asked = AskQuestions.fromRawInput(raw)
        fun step(status: StepStatus, text: String) = Step("3/c1", StepKind.OTHER, Steps.ASK_USER, "ask_user", null, null, null, status, text,
            emptyList(), null, 0, null, asked = asked)
        assertNull(AskRecords.of(step(StepStatus.RUNNING, "")))
        assertEquals(AskRecord.Cancelled, AskRecords.of(step(StepStatus.FAILED, "No one can answer questions here.")))
        val done = AskRecords.of(step(StepStatus.DONE, "\"用哪种数据库？🗄\" = PostgreSQL\n\"要哪些功能？\" = 日志, 通知\n\"为什么？\n说说原因\" = (no answer)\nGo on with these answers in mind.\n"))
        assertEquals(listOf("PostgreSQL", "日志, 通知", null), (done as AskRecord.Answered).rows.map { it.answer })
        assertNull("别的工具不留", AskRecords.of(step(StepStatus.DONE, "").copy(tool = "shell")))
    }
}
