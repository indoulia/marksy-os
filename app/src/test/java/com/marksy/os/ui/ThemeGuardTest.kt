package com.marksy.os.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Screens style themselves only through MarksyTheme, MarksyType, MarksyShape, MarksySpace, MarksySize, MarksyElevation,
 * MarksyDraw, MarksyGesture, the shared components and MarksyFormat. Any one-off choice below fails the build, except the fixed [exceptions]; there is no
 * baseline to refresh, so new styling cannot slip in by updating a counts file.
 */
class ThemeGuardTest {
    private class Rule(val name: String, val pattern: Regex)

    private companion object {
        const val DP = """\d+(?:\.\d+)?\.dp"""
    }

    private val rules = listOf(
        Rule("colour code", Regex("""Color\(0x""")),
        Rule("font size", Regex("""\.sp\b""")),
        Rule("corner radius", Regex("""RoundedCornerShape\(|CornerSize\(""")),
        Rule("named colour", Regex("""Color\.(White|Black|Gray|LightGray|DarkGray|Red|Green|Blue|Yellow|Cyan|Magenta)\b""")),
        Rule("text style", Regex("""(?<![A-Za-z])TextStyle\(""")),
        Rule("stock Material control", Regex("""(?<![A-Za-z.])(Button|OutlinedButton|TextButton|IconButton|Card|AlertDialog|OutlinedTextField|TextField|FilterChip|AssistChip|SuggestionChip|InputChip|HorizontalDivider|Divider|CircularProgressIndicator|Switch|DropdownMenu|DropdownMenuItem|ModalBottomSheet|DatePickerDialog|Checkbox|TriStateCheckbox|RadioButton|Slider|RangeSlider|TopAppBar|CenterAlignedTopAppBar|MediumTopAppBar|LargeTopAppBar|BottomAppBar|NavigationBar|NavigationBarItem|NavigationRail|Badge|BadgedBox|TabRow|ScrollableTabRow|Tab|FloatingActionButton|SmallFloatingActionButton|ExtendedFloatingActionButton|LinearProgressIndicator|ElevatedCard|OutlinedCard|ElevatedButton|FilledTonalButton|FilledIconButton|OutlinedIconButton|ListItem|Snackbar|ElevatedFilterChip|ElevatedAssistChip|ElevatedSuggestionChip)\(""")),
        Rule("see-through literal", Regex("""(?:alpha\s*=\s*|\.alpha\()\.?\d|const val \w*ALPHA\b""")),
        Rule("rupee as Rs", Regex("""\bRs\.? ?\$|"Rs\.? ?"""")),
        Rule("minus sign", Regex(""""-\$|"-" *\+|"−"""")),
        // Logs may carry it; a screen says what failed in its own words.
        Rule("exception text", Regex("""(?m)^(?!.*\b(?:DiagLog|Log)\.\w\().*\$\{(?:e|it|error|err|ex|t|throwable|exception|cause)\.(?:message|localizedMessage)\}""")),
        Rule("toast", Regex("""Toast\.makeText""")),
        Rule("date pattern", Regex("""DateTimeFormatter\.ofPattern|SimpleDateFormat\(""")),
        Rule("number format", Regex("""String\.format\(|"%[-+0-9.,]*[df]"""")),
        Rule("spacing literal", Regex("""(?:(?:padding|spacedBy)\([^)]*?|Spacer\(Modifier\.(?:width|height)\()$DP""")),
        Rule("size literal", Regex("""\.(?:height|width|size|heightIn|widthIn|sizeIn|requiredSize|requiredHeight|requiredWidth|requiredSizeIn|defaultMinSize|offset)\([^)]*?$DP""")),
        Rule("elevation literal", Regex("""(?:shadow\(|[Ee]levation\s*=\s*)[^)]*?$DP""")),
        Rule("border width", Regex("""(?:border\(|BorderStroke\(|strokeWidth\s*=\s*)\s*$DP""")),
        Rule("drawing literal", Regex("""$DP\.toPx\(\)""")),
        Rule("hand-built list", Regex("""(?<![A-Za-z])LazyColumn\(""")),
        Rule("hand-built card", Regex("""(?<![A-Za-z])marksyCard\(""")),
        Rule("type override", Regex("""FontWeight\.Black|letterSpacing =|lineHeight =|fontFamily =|FontFamily\."""))
    )

    // Any dp the named rules leave: a constant, a default argument, a sum.
    private val dpLiteral = Rule("dp literal", Regex("""(?<![\w.])$DP\b"""))

    // The theme itself, and the loader that draws the one spinner.
    private val themeFiles = setOf(
        "com/marksy/os/ui/MarksyTheme.kt", "com/marksy/os/ui/MarksyComponents.kt", "com/marksy/os/MarksyFormat.kt", "com/marksy/os/ui/Refresh.kt"
    )

    // Not display styling; each entry is exact (a stale one fails too). Add one only with the user's agreement.
    private val exceptions = mapOf(
        // Parses dates out of message text.
        "com/marksy/os/intelligence/EventExtractor.kt" to mapOf("date pattern" to 2),
        // Formats coordinates into the weather API URL.
        "com/marksy/os/weather/WeatherRepository.kt" to mapOf("number format" to 1)
    )

    @Test
    fun noScreenAddsItsOwnStyling() {
        val root = File("src/main/java")
        val found = root.walkTopDown().filter { it.extension == "kt" }
            .map { it.relativeTo(root).invariantSeparatorsPath to it }
            .filter { (path, _) -> path !in themeFiles }
            .flatMap { (path, file) ->
                val code = file.readLines().filterNot { it.trimStart().startsWith("import ") }.joinToString("\n")
                val rest = rules.fold(code) { left, rule -> rule.pattern.replace(left, "") }
                rules.map { Triple(path, it.name, it.pattern.findAll(code).count()) } + Triple(path, dpLiteral.name, dpLiteral.pattern.findAll(rest).count())
            }
            .filter { it.third > 0 }
            .toList()
        val problems = found.mapNotNull { (path, rule, n) ->
            val allowed = exceptions[path]?.get(rule) ?: 0
            if (n > allowed) "$path: $n $rule${if (allowed > 0) " (allowed $allowed)" else ""}" else null
        } + exceptions.flatMap { (path, allowed) ->
            allowed.mapNotNull { (rule, n) ->
                val actual = found.firstOrNull { it.first == path && it.second == rule }?.third ?: 0
                if (actual < n) "$path: exception for $n $rule but only $actual found; tighten the exception" else null
            }
        }
        assertTrue("Use the Marksy theme instead:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    // Owner 2026-12-05: a name or title (strategy, source, company, symbol, page) wraps to two lines, never cut to one.
    @Test
    fun namesAreNeverCutToOneLine() {
        val text = Regex("""(?<![A-Za-z.])Text\(""")
        val name = Regex("""^\s*(?:[a-z]\w*\.)*(?:name|companyName|sourceName|channelName|symbol|title|headline)\b""")
        val cut = Regex("""maxLines = 1\b|softWrap = false""")
        val root = File("src/main/java")
        val problems = root.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            val code = file.readText()
            text.findAll(code).mapNotNull { m ->
                var depth = 1
                var end = m.range.last + 1
                while (depth > 0 && end < code.length) { when (code[end]) { '(' -> depth++; ')' -> depth-- }; end++ }
                val call = code.substring(m.range.last + 1, end - 1)
                if (name.containsMatchIn(call) && cut.containsMatchIn(call)) "${file.relativeTo(root).invariantSeparatorsPath}:${code.take(m.range.first).count { it == '\n' } + 1}" else null
            }
        }.toList()
        assertTrue("Let the name wrap: maxLines = 2, overflow = TextOverflow.Ellipsis\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    // Owner 2026-12-05: one wording; a button, header, card or link label is sentence case ("Manage account"), names aside.
    @Test
    fun labelsAreSentenceCase() {
        val call = Regex("""(?<![A-Za-z.])(?:MarksyButton|SettingsCard|SectionLabel|MarksyCardHeader|EmptyState|Pill|Link|Collapsible)\(""")
        val literal = Regex(""""((?:[^"\\$]|\\.|\$\{[^}]*\}|\$\w+)*)"""")
        val names = setOf(
            "Marksy", "Upstox", "Nifty", "Sensex", "Gemma", "Kaggle", "Google", "Gmail", "Telegram", "India", "Android",
            "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
        )
        val root = File("src/main/java")
        val problems = root.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            val code = file.readText()
            call.findAll(code).flatMap { m ->
                var depth = 0
                var end = m.range.last + 1
                while (end < code.length && !(depth == 0 && (code[end] == ',' || code[end] == ')'))) { when (code[end]) { '(' -> depth++; ')' -> depth-- }; end++ }
                literal.findAll(code.substring(m.range.last + 1, end)).mapNotNull { lit ->
                    val bad = lit.groupValues[1].split(' ').filter { w -> w.any(Char::isLetter) }.drop(1).map { it.trim('.', ',', '?', '!', ':', '…', '›', '(', ')') }
                        .firstOrNull { it.matches(Regex("[A-Z][a-z]+")) && it !in names }
                    bad?.let { "${file.relativeTo(root).invariantSeparatorsPath}:${code.take(m.range.first).count { c -> c == '\n' } + 1} \"${lit.groupValues[1]}\"" }
                }
            }
        }.toList()
        assertTrue("Write labels in sentence case:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    // The theme files declare the tokens and their components use them: a dp or sp number sits only on a token's own line.
    @Test
    fun themeComponentsUseTokens() {
        val declaration = Regex("""^\s*(?:(?:private|internal)\s+)?val\s+\w+\s*=""")
        val literal = Regex("""(?<![\w.])\d+(?:\.\d+)?\.(?:dp|sp)\b""")
        val problems = themeFiles.flatMap { path ->
            File("src/main/java", path).readLines().withIndex()
                .filter { (_, line) -> literal.containsMatchIn(line) && !declaration.containsMatchIn(line) }
                .map { (i, line) -> "$path:${i + 1}: ${line.trim()}" }
        }
        assertTrue("Declare a token in MarksyTheme.kt and use it:\n" + problems.joinToString("\n"), problems.isEmpty())
    }
}
