package io.github.miyu_agent.litemiyu.markdown.code

/**
 * 代码着色认哪些语言、每种认什么：照终端（LiteMiyu 核心 `resources/tui/code.json`，49f8d6d）逐条转写，同一套语言、同一套字段；
 * 别名另加了 miyu-web（`resources/markdown.json` 的 `highlight.aliases`）里有、终端没有的几个。
 *
 * 表只是一串构造调用：一种语言的关键字、类型、常量是一行空格隔开的字，第一次用到这种语言时才切成集合（同终端「用到哪种语言才解
 * 哪种」，LM-43）。
 */
class Language internal constructor(
    /** 名字和别名，小写；第一个是正名。 */
    val names: List<String>,
    private val keywordWords: String,
    private val typeWords: String,
    private val constantWords: String,
    /** 行注释的记号；空的是没有。 */
    val comment: String,
    /** 块注释的头和尾（能跨行）；没有的是 null。 */
    val block: Pair<String, String>?,
    /** 键和值之间的记号（`:`、`=`）；空的是不认键。 */
    val keys: String,
    private val flags: Int,
) {
    fun has(flag: Int): Boolean = flags and flag != 0

    /** 关键字：不分大小写的语言存小写。 */
    val keywords: Set<String> by lazy { split(keywordWords, has(IGNORE_CASE)) }
    val types: Set<String> by lazy { split(typeWords, false) }
    val constants: Set<String> by lazy { split(constantWords, false) }

    fun isKeyword(word: String): Boolean = if (has(IGNORE_CASE)) word.lowercase() in keywords else word in keywords

    override fun toString(): String = names.first()

    companion object {
        /** 关键字不分大小写（SQL、Dockerfile）。 */
        const val IGNORE_CASE = 1

        /** 大写开头、带小写的名字当类型（`Vec`、`String`）。 */
        const val CAPITAL_TYPES = 1 shl 1

        /** 单引号括起来的也是字符串。 */
        const val SINGLE_QUOTES = 1 shl 2

        /** 反引号括起来的也是字符串。 */
        const val BACKTICKS = 1 shl 3

        /** 三引号字符串（Python），能跨行。 */
        const val TRIPLE_QUOTES = 1 shl 4

        /** `名字!` 是宏（Rust）。 */
        const val MACROS = 1 shl 5

        /** `#[…]` 是属性（Rust）。 */
        const val ATTRIBUTES = 1 shl 6

        /** 一行打头的 `#名字` 是预处理指令。 */
        const val PREPROCESSOR = 1 shl 7

        /** `@名字` 是装饰器、注解。 */
        const val DECORATORS = 1 shl 8

        /** `$名字`、`${…}`、`$(…)` 是变量。 */
        const val VARIABLES = 1 shl 9

        /** `-v`、`--force` 是命令的参数。 */
        const val FLAGS = 1 shl 10

        /** 一行只有 `[段]` 的是段名（TOML、INI）。 */
        const val SECTIONS = 1 shl 11

        /** `<标签 属性="…">`（HTML、XML）。 */
        const val TAGS = 1 shl 12

        /** diff：`+` 开头的行是加的、`-` 开头的是删的。 */
        const val DIFF = 1 shl 13

        private fun split(words: String, lower: Boolean): Set<String> =
            if (words.isEmpty()) emptySet() else words.split(' ').mapTo(HashSet()) { if (lower) it.lowercase() else it }
    }
}

object CodeLanguages {
    private fun L(
        names: String,
        keywords: String = "",
        types: String = "",
        constants: String = "",
        comment: String = "",
        block: Pair<String, String>? = null,
        keys: String = "",
        flags: Int = 0,
    ) = Language(names.split(' '), keywords, types, constants, comment, block, keys, flags)

    private const val IGNORE_CASE = Language.IGNORE_CASE
    private const val CAPITAL_TYPES = Language.CAPITAL_TYPES
    private const val SINGLE_QUOTES = Language.SINGLE_QUOTES
    private const val BACKTICKS = Language.BACKTICKS
    private const val TRIPLE_QUOTES = Language.TRIPLE_QUOTES
    private const val MACROS = Language.MACROS
    private const val ATTRIBUTES = Language.ATTRIBUTES
    private const val PREPROCESSOR = Language.PREPROCESSOR
    private const val DECORATORS = Language.DECORATORS
    private const val VARIABLES = Language.VARIABLES
    private const val FLAGS = Language.FLAGS
    private const val SECTIONS = Language.SECTIONS
    private const val TAGS = Language.TAGS
    private const val DIFF = Language.DIFF

    /** 整张表：第一次找语言时建（没写语言的代码块不建）。 */
    val all: List<Language> by lazy {
        listOf(
        L("rust rs", keywords = "as async await break const continue crate dyn else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where while", types = "i8 i16 i32 i64 i128 isize u8 u16 u32 u64 u128 usize f32 f64 bool char str", constants = "true false", comment = "//", block = "/*" to "*/", flags = CAPITAL_TYPES or MACROS or ATTRIBUTES),
        L("python py python3 py3", keywords = "and as assert async await break class continue def del elif else except False finally for from global if import in is lambda None nonlocal not or pass raise return True try while with yield self", types = "int str float bool list dict set tuple bytes object complex", constants = "True False None", comment = "#", flags = CAPITAL_TYPES or SINGLE_QUOTES or TRIPLE_QUOTES or DECORATORS),
        L("javascript js jsx mjs node cjs", keywords = "async await break case catch class const continue default delete do else export extends false finally for from function if import in instanceof interface let new null of return static super switch this throw true try type typeof undefined var void while yield", constants = "true false null undefined NaN Infinity", comment = "//", block = "/*" to "*/", flags = CAPITAL_TYPES or SINGLE_QUOTES or BACKTICKS or DECORATORS),
        L("go golang", keywords = "break case chan const continue default defer else fallthrough false for func go goto if import interface map nil package range return select struct switch true type var", types = "int int8 int16 int32 int64 uint uint8 uint16 uint32 uint64 uintptr float32 float64 complex64 complex128 string bool byte rune error any", constants = "true false nil iota", comment = "//", block = "/*" to "*/", flags = SINGLE_QUOTES or BACKTICKS),
        L("c cpp c++ cc h hpp cxx hxx", keywords = "auto bool break case char class const continue default delete do double else enum extern false float for if include inline int long namespace new nullptr private public return short signed sizeof static struct switch template this true typedef union unsigned using virtual void while", types = "int char float double void long short unsigned signed bool size_t ssize_t uint8_t uint16_t uint32_t uint64_t int8_t int16_t int32_t int64_t auto", constants = "true false NULL nullptr", comment = "//", block = "/*" to "*/", flags = CAPITAL_TYPES or SINGLE_QUOTES or PREPROCESSOR),
        L("java kotlin kt", keywords = "abstract boolean break case catch class continue default do else enum extends false final finally for fun if implements import instanceof interface new null override package private protected public return static super switch this throw true try val var void while", types = "int long double float boolean char byte short void var", constants = "true false null", comment = "//", block = "/*" to "*/", flags = CAPITAL_TYPES or SINGLE_QUOTES or DECORATORS),
        L("bash sh shell zsh console fish ksh shell-script", keywords = "case do done elif else esac export fi for function if in local return then until while echo cd", constants = "true false", comment = "#", flags = SINGLE_QUOTES or BACKTICKS or VARIABLES or FLAGS),
        L("sql sqlite sqlite3 psql postgres postgresql mysql", keywords = "select from where insert into values update set delete create table index drop alter join left right inner outer on group by order having limit and or not null as distinct union primary key SELECT FROM WHERE INSERT INTO VALUES UPDATE SET DELETE CREATE TABLE INDEX DROP ALTER JOIN LEFT RIGHT INNER OUTER ON GROUP BY ORDER HAVING LIMIT AND OR NOT NULL AS DISTINCT UNION PRIMARY KEY", types = "int integer bigint smallint varchar char text boolean date timestamp numeric decimal float real serial json jsonb uuid", constants = "null true false", comment = "--", block = "/*" to "*/", flags = IGNORE_CASE or SINGLE_QUOTES),
        L("lua", keywords = "and break do else elseif end false for function if in local nil not or repeat return then true until while", constants = "true false nil", comment = "--", block = "--[[" to "]]", flags = SINGLE_QUOTES),
        L("toml ini", keywords = "true false", constants = "true false", comment = "#", keys = "=", flags = SINGLE_QUOTES or SECTIONS),
        L("yaml yml", keywords = "true false null", constants = "true false null yes no ~", comment = "#", keys = ":", flags = SINGLE_QUOTES),
        L("json jsonc json5", keywords = "true false null", constants = "true false null", comment = "//", block = "/*" to "*/", keys = ":"),
        L("typescript ts tsx", keywords = "abstract as async await break case catch class const continue debugger declare default delete do else enum export extends finally for from function get if implements import in instanceof interface is keyof let module namespace new of private protected public readonly return set static super switch this throw try type typeof var void while with yield satisfies", types = "string number boolean any unknown never void object symbol bigint", constants = "true false null undefined NaN Infinity", comment = "//", block = "/*" to "*/", flags = CAPITAL_TYPES or SINGLE_QUOTES or BACKTICKS or DECORATORS),
        L("csharp cs c#", keywords = "abstract as async await base break case catch class const continue default delegate do else enum event explicit extern finally fixed for foreach goto if implicit in interface internal is lock namespace new operator out override params private protected public readonly ref return sealed sizeof stackalloc static struct switch this throw try typeof unchecked unsafe using virtual volatile while record init get set", types = "int long short byte uint ulong ushort sbyte float double decimal bool char string object var void dynamic", constants = "true false null", comment = "//", block = "/*" to "*/", flags = CAPITAL_TYPES or PREPROCESSOR),
        L("swift", keywords = "associatedtype class deinit enum extension fileprivate func import init inout internal let open operator private protocol public rethrows static struct subscript typealias var break case continue default defer do else fallthrough for guard if in repeat return switch where while as catch is super self throw throws try async await some any", types = "Int Int8 Int16 Int32 Int64 UInt Double Float Bool String Character Void", constants = "true false nil", comment = "//", block = "/*" to "*/", flags = CAPITAL_TYPES or DECORATORS),
        L("ruby rb", keywords = "alias and begin break case class def defined? do else elsif end ensure for if in module next not or redo rescue retry return self super then undef unless until when while yield require attr_accessor attr_reader puts", constants = "true false nil", comment = "#", flags = CAPITAL_TYPES or SINGLE_QUOTES or DECORATORS),
        L("php", keywords = "abstract and array as break case catch class clone const continue declare default do echo else elseif empty enddeclare endfor endforeach endif endswitch endwhile extends final finally fn for foreach function global goto if implements include include_once instanceof insteadof interface isset list match namespace new or print private protected public readonly require require_once return static switch throw trait try unset use var while yield", types = "int float string bool array object mixed void callable iterable", constants = "true false null TRUE FALSE NULL", comment = "//", block = "/*" to "*/", flags = CAPITAL_TYPES or SINGLE_QUOTES or VARIABLES),
        L("powershell ps1 pwsh", keywords = "begin break catch class continue data do dynamicparam else elseif end exit filter finally for foreach function if in param process return switch throw trap try until while", comment = "#", block = "<#" to "#>", flags = IGNORE_CASE or SINGLE_QUOTES or VARIABLES or FLAGS),
        L("html xml svg vue htm xhtml", block = "<!--" to "-->", flags = SINGLE_QUOTES or TAGS),
        L("css scss less sass", constants = "important", block = "/*" to "*/", keys = ":", flags = SINGLE_QUOTES),
        L("dockerfile docker", keywords = "from run cmd copy add env arg workdir expose entrypoint user volume label healthcheck shell stopsignal onbuild as", comment = "#", flags = IGNORE_CASE or SINGLE_QUOTES or VARIABLES or FLAGS),
        L("makefile make mk", keywords = "ifeq ifneq ifdef ifndef else endif include define endef export override", comment = "#", flags = VARIABLES),
        L("diff patch", flags = DIFF),
        )
    }

    /**
     * 照代码块围栏上写的语言找（不分大小写、去掉两头的空白；`python title="x"` 只看第一个词）；没写的、没登记的是 null（照原样单色）。
     */
    fun find(name: String?): Language? {
        val key = name?.trim()?.substringBefore(' ')?.lowercase()
        if (key.isNullOrEmpty()) return null
        return all.firstOrNull { key in it.names }
    }

    /**
     * 照文件的路径找（差异页、读文件的结果）：先认整个文件名（`Dockerfile`、`Makefile`），再认扩展名（就是表里的名字和别名，
     * 另加 [EXTENSIONS] 里几个不是语言名的）。认不出的是 null。
     */
    fun forPath(path: String): Language? {
        val name = path.substringAfterLast('/').lowercase()
        FILE_NAMES[name]?.let { return find(it) }
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        val ext = name.substring(dot + 1)
        return find(EXTENSIONS[ext] ?: ext)
    }

    private val FILE_NAMES = mapOf("dockerfile" to "dockerfile", "containerfile" to "dockerfile", "makefile" to "makefile", "gnumakefile" to "makefile")

    /** 扩展名不是表里的名字、别名的（`kts` 是 Kotlin 脚本……）。 */
    private val EXTENSIONS = mapOf("kts" to "kotlin", "pyw" to "python", "pyi" to "python", "mts" to "typescript", "cts" to "typescript")
}
