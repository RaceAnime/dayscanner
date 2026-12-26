package com.dayscanner.app.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Lightweight 100% offline Python 3 core interpreter written in pure Kotlin.
 * Supports variables, f-strings, arithmetic, lists/dicts/tuples/slices,
 * list comprehensions, if/elif/else, for/while loops, break/continue,
 * def functions with recursion & defaults, input(), print(), and math module.
 * Enforces a step & time budget so infinite loops can never hang the app.
 */
object MiniPythonRunner {

    private class ReturnSig(val value: Any?) : RuntimeException(null, null, false, false)
    private class BreakSig : RuntimeException(null, null, false, false)
    private class ContinueSig : RuntimeException(null, null, false, false)

    private data class PyFunc(
        val name: String,
        val params: List<Pair<String, String?>>,
        val body: List<Line>,
        val closure: MutableMap<String, Any?>
    )

    private data class Line(val indent: Int, val text: String, val lineNo: Int)

    fun run(code: String, stdin: String = ""): CodeRunResult {
        val startMs = System.currentTimeMillis()
        val deadlineMs = startMs + 4500L
        var steps = 0
        val maxSteps = 220_000

        val stdout = StringBuilder()
        val stdinLines = if (stdin.isEmpty()) emptyList() else stdin.lines()
        var stdinIdx = 0

        fun tick(lineNo: Int) {
            if (++steps > maxSteps || System.currentTimeMillis() > deadlineMs) {
                error("Execution limit reached (possible infinite loop) near line $lineNo")
            }
        }

        val globals = mutableMapOf<String, Any?>()
        val mathMod = mapOf<String, Any?>(
            "pi" to PI,
            "e" to Math.E,
            "sqrt" to { args: List<Any?> -> sqrt(asDouble(args[0])) },
            "pow" to { args: List<Any?> -> asDouble(args[0]).pow(asDouble(args[1])) },
            "sin" to { args: List<Any?> -> sin(asDouble(args[0])) },
            "cos" to { args: List<Any?> -> cos(asDouble(args[0])) },
            "tan" to { args: List<Any?> -> tan(asDouble(args[0])) },
            "floor" to { args: List<Any?> -> floor(asDouble(args[0])).toLong() },
            "ceil" to { args: List<Any?> -> ceil(asDouble(args[0])).toLong() },
            "log" to { args: List<Any?> -> if (args.size == 2) ln(asDouble(args[0])) / ln(asDouble(args[1])) else ln(asDouble(args[0])) },
            "factorial" to { args: List<Any?> ->
                val n = asLong(args[0]).coerceIn(0, 20)
                var r = 1L
                for (k in 2..n) r *= k
                r
            },
            "gcd" to { args: List<Any?> ->
                var a = abs(asLong(args[0])); var b = abs(asLong(args[1]))
                while (b != 0L) { val t = a % b; a = b; b = t }
                a
            }
        )

        fun pyStr(v: Any?): String = when (v) {
            null -> "None"
            true -> "True"
            false -> "False"
            is Double -> if (v % 1.0 == 0.0 && abs(v) < 1e15) String.format("%.1f", v) else v.toString()
            is MutableList<*> -> "[" + v.joinToString(", ") { pyRepr(it) } + "]"
            is List<*> -> "(" + v.joinToString(", ") { pyRepr(it) } + if (v.size == 1) ",)" else ")"
            is MutableMap<*, *> -> "{" + v.entries.joinToString(", ") { "${pyRepr(it.key)}: ${pyRepr(it.value)}" } + "}"
            else -> v.toString()
        }

        fun pyBool(v: Any?): Boolean = when (v) {
            null -> false
            is Boolean -> v
            is Long -> v != 0L
            is Double -> v != 0.0
            is String -> v.isNotEmpty()
            is Collection<*> -> v.isNotEmpty()
            is Map<*, *> -> v.isNotEmpty()
            else -> true
        }

        fun toIterable(v: Any?): List<Any?> = when (v) {
            is List<*> -> v.toList()
            is String -> v.map { it.toString() }
            is Map<*, *> -> v.keys.toList()
            else -> error("Object is not iterable: $v")
        }

        var execBlockRef: (List<Line>, MutableMap<String, Any?>) -> Unit = { _, _ -> }

        fun evalExpr(raw: String, env: MutableMap<String, Any?>, lineNo: Int): Any? {
            tick(lineNo)
            val s = raw.trim()
            if (s.isEmpty()) return null

            // List comprehension: [expr for x in iterable (if cond)]
            if (s.startsWith("[") && s.endsWith("]") && findMatchingBracket(s, 0, '[', ']') == s.lastIndex) {
                val inner = s.substring(1, s.lastIndex).trim()
                val forIdx = findTopLevelKeyword(inner, "for")
                if (forIdx > 0) {
                    val exprPart = inner.substring(0, forIdx).trim()
                    val rest = inner.substring(forIdx + 3).trim()
                    val inIdx = findTopLevelKeyword(rest, "in")
                    if (inIdx > 0) {
                        val varName = rest.substring(0, inIdx).trim()
                        val afterIn = rest.substring(inIdx + 2).trim()
                        val ifIdx = findTopLevelKeyword(afterIn, "if")
                        val iterExpr = if (ifIdx > 0) afterIn.substring(0, ifIdx).trim() else afterIn
                        val condExpr = if (ifIdx > 0) afterIn.substring(ifIdx + 2).trim() else null
                        val items = toIterable(evalExpr(iterExpr, env, lineNo))
                        val outList = mutableListOf<Any?>()
                        for (item in items) {
                            val subEnv = env.toMutableMap()
                            subEnv[varName] = item
                            if (condExpr == null || pyBool(evalExpr(condExpr, subEnv, lineNo))) {
                                outList.add(evalExpr(exprPart, subEnv, lineNo))
                            }
                        }
                        return outList
                    }
                }
            }

            // Logical OR
            val orParts = splitTopLevelKeyword(s, "or")
            if (orParts.size > 1) {
                var last: Any? = false
                for (p in orParts) {
                    last = evalExpr(p, env, lineNo)
                    if (pyBool(last)) return last
                }
                return last
            }
            // Logical AND
            val andParts = splitTopLevelKeyword(s, "and")
            if (andParts.size > 1) {
                var last: Any? = true
                for (p in andParts) {
                    last = evalExpr(p, env, lineNo)
                    if (!pyBool(last)) return last
                }
                return last
            }
            // Logical NOT
            if (s.startsWith("not ") && !s.startsWith("not_")) {
                return !pyBool(evalExpr(s.substring(4), env, lineNo))
            }

            // Comparisons
            val cmpOps = listOf("not in", "==", "!=", "<=", ">=", "<", ">", "in")
            val cmpParts = splitComparison(s, cmpOps)
            if (cmpParts != null) {
                val (operands, ops) = cmpParts
                var left = evalExpr(operands[0], env, lineNo)
                for (k in ops.indices) {
                    val right = evalExpr(operands[k + 1], env, lineNo)
                    val ok = when (ops[k]) {
                        "==" -> pyEquals(left, right)
                        "!=" -> !pyEquals(left, right)
                        "<" -> compareVals(left, right) < 0
                        "<=" -> compareVals(left, right) <= 0
                        ">" -> compareVals(left, right) > 0
                        ">=" -> compareVals(left, right) >= 0
                        "in" -> containsVal(right, left)
                        "not in" -> !containsVal(right, left)
                        else -> false
                    }
                    if (!ok) return false
                    left = right
                }
                return true
            }

            // Additive (+, -)
            splitBinaryRight(s, listOf("+", "-"))?.let { (l, op, r) ->
                if (l.isNotEmpty()) {
                    val lv = evalExpr(l, env, lineNo)
                    val rv = evalExpr(r, env, lineNo)
                    return if (op == "+") pyAdd(lv, rv) else pySub(lv, rv)
                }
            }
            // Multiplicative (*, //, /, %)
            splitBinaryRight(s, listOf("//", "*", "/", "%"))?.let { (l, op, r) ->
                val lv = evalExpr(l, env, lineNo)
                val rv = evalExpr(r, env, lineNo)
                return when (op) {
                    "*" -> pyMul(lv, rv)
                    "//" -> floor(asDouble(lv) / asDouble(rv)).toLong()
                    "/" -> asDouble(lv) / asDouble(rv)
                    "%" -> pyMod(lv, rv)
                    else -> null
                }
            }
            // Power (**)
            splitBinaryLeft(s, "**")?.let { (l, r) ->
                val lv = evalExpr(l, env, lineNo)
                val rv = evalExpr(r, env, lineNo)
                return if (lv is Long && rv is Long && rv >= 0) lv.toDouble().pow(rv.toDouble()).toLong()
                else asDouble(lv).pow(asDouble(rv))
            }

            // Unary +/-
            if (s.startsWith("-")) {
                val v = evalExpr(s.substring(1), env, lineNo)
                return if (v is Long) -v else -asDouble(v)
            }
            if (s.startsWith("+")) return evalExpr(s.substring(1), env, lineNo)

            // f-string
            if ((s.startsWith("f\"") && s.endsWith("\"")) || (s.startsWith("f'") && s.endsWith("'"))) {
                val body = s.substring(2, s.lastIndex)
                val out = StringBuilder()
                var i = 0
                while (i < body.length) {
                    val c = body[i]
                    if (c == '\\' && i + 1 < body.length) {
                        out.append(unescapeChar(body[i + 1])); i += 2
                    } else if (c == '{') {
                        val end = body.indexOf('}', i + 1)
                        if (end == -1) error("Unclosed '{' in f-string on line $lineNo")
                        out.append(pyStr(evalExpr(body.substring(i + 1, end), env, lineNo)))
                        i = end + 1
                    } else {
                        out.append(c); i++
                    }
                }
                return out.toString()
            }

            // String literal
            if (isQuotedString(s)) return unescapeString(s.substring(1, s.lastIndex))

            // Parentheses / Tuple
            if (s.startsWith("(") && findMatchingBracket(s, 0, '(', ')') == s.lastIndex) {
                val inner = s.substring(1, s.lastIndex).trim()
                if (inner.isEmpty()) return emptyList<Any?>()
                val items = splitTopLevelComma(inner)
                if (items.size == 1 && !inner.endsWith(",")) return evalExpr(inner, env, lineNo)
                return items.filter { it.isNotBlank() }.map { evalExpr(it, env, lineNo) }
            }

            // List literal
            if (s.startsWith("[") && findMatchingBracket(s, 0, '[', ']') == s.lastIndex) {
                val inner = s.substring(1, s.lastIndex).trim()
                if (inner.isEmpty()) return mutableListOf<Any?>()
                return splitTopLevelComma(inner).filter { it.isNotBlank() }
                    .map { evalExpr(it, env, lineNo) }.toMutableList()
            }

            // Dict literal
            if (s.startsWith("{") && findMatchingBracket(s, 0, '{', '}') == s.lastIndex) {
                val inner = s.substring(1, s.lastIndex).trim()
                val map = mutableMapOf<Any?, Any?>()
                if (inner.isNotEmpty()) {
                    splitTopLevelComma(inner).filter { it.isNotBlank() }.forEach { pair ->
                        val colon = findTopLevelChar(pair, ':')
                        if (colon == -1) error("Invalid dict entry '$pair' on line $lineNo")
                        map[evalExpr(pair.substring(0, colon), env, lineNo)] = evalExpr(pair.substring(colon + 1), env, lineNo)
                    }
                }
                return map
            }

            // Literals
            when (s) {
                "True" -> return true
                "False" -> return false
                "None" -> return null
            }
            s.toLongOrNull()?.let { return it }
            if (s.contains(".") || s.contains("e", true)) s.toDoubleOrNull()?.let { return it }

            // Postfix: calls, indexing, attribute access
            parsePostfix(s)?.let { (base, op, arg) ->
                return when (op) {
                    "call" -> {
                        val parsedArgs = if (arg.isBlank()) emptyList() else splitTopLevelComma(arg)
                        val posArgs = mutableListOf<Any?>()
                        val kwArgs = mutableMapOf<String, Any?>()
                        for (pa in parsedArgs) {
                            val eq = findTopLevelAssign(pa)
                            if (eq > 0 && isIdent(pa.substring(0, eq).trim())) {
                                kwArgs[pa.substring(0, eq).trim()] = evalExpr(pa.substring(eq + 1), env, lineNo)
                            } else {
                                posArgs.add(evalExpr(pa, env, lineNo))
                            }
                        }
                        // Method call: obj.method(...)
                        val dotIdx = findLastTopLevelDot(base)
                        if (dotIdx > 0) {
                            val obj = evalExpr(base.substring(0, dotIdx), env, lineNo)
                            val mName = base.substring(dotIdx + 1).trim()
                            return callMethod(obj, mName, posArgs, kwArgs, ::pyStr, ::pyBool, lineNo)
                        }
                        val fnName = base.trim()
                        callBuiltinOrUser(
                            fnName, posArgs, kwArgs, env, globals, stdout,
                            readInput = { prompt ->
                                if (prompt.isNotEmpty()) stdout.append(prompt)
                                if (stdinIdx < stdinLines.size) stdinLines[stdinIdx++] else ""
                            },
                            pyStr = ::pyStr,
                            pyBool = ::pyBool,
                            execFn = { fn, callEnv -> execBlockRef(fn.body, callEnv) },
                            lineNo = lineNo
                        )
                    }
                    "index" -> {
                        val obj = evalExpr(base, env, lineNo)
                        if (findTopLevelChar(arg, ':') != -1) {
                            val parts = arg.split(":")
                            val st = parts.getOrNull(0)?.trim()?.takeIf { it.isNotEmpty() }?.let { asLong(evalExpr(it, env, lineNo)).toInt() }
                            val en = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { asLong(evalExpr(it, env, lineNo)).toInt() }
                            val step = parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }?.let { asLong(evalExpr(it, env, lineNo)).toInt() } ?: 1
                            return sliceObj(obj, st, en, step)
                        }
                        val key = evalExpr(arg, env, lineNo)
                        return indexGet(obj, key, lineNo)
                    }
                    "attr" -> {
                        val obj = evalExpr(base, env, lineNo)
                        if (obj is Map<*, *> && obj.containsKey(arg)) return obj[arg]
                        error("Unknown attribute '$arg' on line $lineNo")
                    }
                    else -> null
                }
            }

            // Variable lookup
            if (isIdent(s)) {
                if (env.containsKey(s)) return env[s]
                if (globals.containsKey(s)) return globals[s]
                error("Name '$s' is not defined (line $lineNo)")
            }

            error("Cannot evaluate '$s' on line $lineNo")
        }

        fun executeBlock(lines: List<Line>, env: MutableMap<String, Any?>) {
            var i = 0
            while (i < lines.size) {
                val ln = lines[i]
                tick(ln.lineNo)
                val t = ln.text.trim()
                if (t.isEmpty() || t == "pass") { i++; continue }

                when {
                    t.startsWith("import ") -> {
                        val mod = t.removePrefix("import ").trim()
                        if (mod == "math") env["math"] = mathMod
                        i++
                    }
                    t.startsWith("from math import ") -> {
                        t.removePrefix("from math import ").split(",").forEach { n ->
                            val k = n.trim()
                            if (mathMod.containsKey(k)) env[k] = mathMod[k]
                        }
                        i++
                    }
                    t == "break" -> throw BreakSig()
                    t == "continue" -> throw ContinueSig()
                    t.startsWith("return") && (t.length == 6 || t[6] == ' ') -> {
                        val expr = t.removePrefix("return").trim()
                        val valOut = if (expr.isEmpty()) null else evalExpr(expr, env, ln.lineNo)
                        throw ReturnSig(valOut)
                    }
                    t.startsWith("def ") -> {
                        val paren = t.indexOf('(')
                        val close = findMatchingBracket(t, paren, '(', ')')
                        val name = t.substring(4, paren).trim()
                        val paramList = t.substring(paren + 1, close).let { p ->
                            if (p.isBlank()) emptyList() else splitTopLevelComma(p).map { raw ->
                                val eq = findTopLevelAssign(raw)
                                if (eq > 0) raw.substring(0, eq).trim() to raw.substring(eq + 1).trim()
                                else raw.trim() to null
                            }
                        }
                        val (body, nextIdx) = collectBlock(lines, i + 1, ln.indent)
                        env[name] = PyFunc(name, paramList, body, env)
                        if (env === globals) globals[name] = env[name]
                        i = nextIdx
                    }
                    t.startsWith("if ") || t.startsWith("if(") -> {
                        var executed = false
                        var curIdx = i
                        while (curIdx < lines.size) {
                            val cl = lines[curIdx]
                            val ct = cl.text.trim()
                            if (cl.indent != ln.indent) break
                            val (condStr, isElse) = when {
                                ct == "else:" -> null to true
                                ct.startsWith("if ") && ct.endsWith(":") && curIdx == i -> ct.substring(3, ct.lastIndex).trim() to false
                                ct.startsWith("elif ") && ct.endsWith(":") -> ct.substring(5, ct.lastIndex).trim() to false
                                else -> break
                            }
                            val (body, nextIdx) = collectBlock(lines, curIdx + 1, ln.indent)
                            if (!executed && (isElse || pyBool(evalExpr(condStr!!, env, cl.lineNo)))) {
                                executed = true
                                executeBlock(body, env)
                            }
                            curIdx = nextIdx
                            if (isElse) break
                        }
                        i = curIdx
                    }
                    t.startsWith("while ") && t.endsWith(":") -> {
                        val cond = t.substring(6, t.lastIndex).trim()
                        val (body, nextIdx) = collectBlock(lines, i + 1, ln.indent)
                        while (pyBool(evalExpr(cond, env, ln.lineNo))) {
                            tick(ln.lineNo)
                            try { executeBlock(body, env) }
                            catch (_: BreakSig) { break }
                            catch (_: ContinueSig) { continue }
                        }
                        i = nextIdx
                    }
                    t.startsWith("for ") && t.endsWith(":") -> {
                        val inner = t.substring(4, t.lastIndex).trim()
                        val inIdx = findTopLevelKeyword(inner, "in")
                        if (inIdx == -1) error("Invalid for loop syntax on line ${ln.lineNo}")
                        val targets = inner.substring(0, inIdx).split(",").map { it.trim() }
                        val iterVal = toIterable(evalExpr(inner.substring(inIdx + 2), env, ln.lineNo))
                        val (body, nextIdx) = collectBlock(lines, i + 1, ln.indent)
                        for (item in iterVal) {
                            tick(ln.lineNo)
                            if (targets.size == 1) env[targets[0]] = item
                            else {
                                val parts = toIterable(item)
                                targets.forEachIndexed { k, name -> env[name] = parts.getOrNull(k) }
                            }
                            try { executeBlock(body, env) }
                            catch (_: BreakSig) { break }
                            catch (_: ContinueSig) { continue }
                        }
                        i = nextIdx
                    }
                    else -> {
                        // Augmented assignment (+=, -=, *=, /=, //=, %=)
                        val aug = listOf("//=", "**=", "+=", "-=", "*=", "/=", "%=").firstOrNull { findTopLevelStr(t, it) > 0 }
                        if (aug != null) {
                            val idx = findTopLevelStr(t, aug)
                            val lhs = t.substring(0, idx).trim()
                            val rhs = evalExpr(t.substring(idx + aug.length), env, ln.lineNo)
                            val cur = evalExpr(lhs, env, ln.lineNo)
                            val updated = when (aug) {
                                "+=" -> pyAdd(cur, rhs)
                                "-=" -> pySub(cur, rhs)
                                "*=" -> pyMul(cur, rhs)
                                "//=" -> floor(asDouble(cur) / asDouble(rhs)).toLong()
                                "/=" -> asDouble(cur) / asDouble(rhs)
                                "%=" -> pyMod(cur, rhs)
                                "**=" -> asDouble(cur).pow(asDouble(rhs))
                                else -> rhs
                            }
                            assignTarget(lhs, updated, env, ::evalExpr, ln.lineNo)
                        } else {
                            val eq = findTopLevelAssign(t)
                            if (eq > 0) {
                                val lhs = t.substring(0, eq).trim()
                                val rhs = evalExpr(t.substring(eq + 1), env, ln.lineNo)
                                val lhsParts = splitTopLevelComma(lhs)
                                if (lhsParts.size > 1) {
                                    val items = toIterable(rhs)
                                    lhsParts.forEachIndexed { k, target ->
                                        assignTarget(target.trim(), items.getOrNull(k), env, ::evalExpr, ln.lineNo)
                                    }
                                } else {
                                    assignTarget(lhs, rhs, env, ::evalExpr, ln.lineNo)
                                }
                            } else {
                                evalExpr(t, env, ln.lineNo)
                            }
                        }
                        i++
                    }
                }
            }
        }

        return try {
            execBlockRef = ::executeBlock
            val lines = code.lines().mapIndexedNotNull { idx, raw ->
                val cleaned = stripInlineComment(raw)
                val trimmed = cleaned.trim()
                if (trimmed.isEmpty()) null
                else {
                    var indent = 0
                    for (ch in cleaned) {
                        if (ch == ' ') indent++
                        else if (ch == '\t') indent += 4
                        else break
                    }
                    Line(indent, trimmed, idx + 1)
                }
            }
            executeBlock(lines, globals)
            CodeRunResult(stdout.toString().trimEnd(), "", System.currentTimeMillis() - startMs)
        } catch (e: ReturnSig) {
            CodeRunResult(stdout.toString().trimEnd(), "", System.currentTimeMillis() - startMs)
        } catch (e: Exception) {
            CodeRunResult(stdout.toString().trimEnd(), e.localizedMessage ?: "Runtime error", System.currentTimeMillis() - startMs)
        }
    }

    // -----------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------
    private fun collectBlock(lines: List<Line>, startIdx: Int, parentIndent: Int): Pair<List<Line>, Int> {
        val body = mutableListOf<Line>()
        var j = startIdx
        while (j < lines.size && lines[j].indent > parentIndent) {
            body.add(lines[j]); j++
        }
        return body to j
    }

    private fun assignTarget(
        lhs: String,
        value: Any?,
        env: MutableMap<String, Any?>,
        eval: (String, MutableMap<String, Any?>, Int) -> Any?,
        lineNo: Int
    ) {
        if (lhs.endsWith("]")) {
            val br = lhs.indexOf('[')
            if (br > 0) {
                val obj = eval(lhs.substring(0, br), env, lineNo)
                val key = eval(lhs.substring(br + 1, lhs.lastIndex), env, lineNo)
                when (obj) {
                    is MutableList<*> -> {
                        val idx = normIdx(asLong(key).toInt(), obj.size)
                        @Suppress("UNCHECKED_CAST")
                        (obj as MutableList<Any?>)[idx] = value
                    }
                    is MutableMap<*, *> -> {
                        @Suppress("UNCHECKED_CAST")
                        (obj as MutableMap<Any?, Any?>)[key] = value
                    }
                    else -> error("Cannot assign index on line $lineNo")
                }
                return
            }
        }
        env[lhs] = value
    }

    @Suppress("UNCHECKED_CAST")
    private fun callBuiltinOrUser(
        name: String,
        pos: List<Any?>,
        kw: Map<String, Any?>,
        env: MutableMap<String, Any?>,
        globals: MutableMap<String, Any?>,
        stdout: StringBuilder,
        readInput: (String) -> String,
        pyStr: (Any?) -> String,
        pyBool: (Any?) -> Boolean,
        execFn: (PyFunc, MutableMap<String, Any?>) -> Unit,
        lineNo: Int
    ): Any? {
        when (name) {
            "print" -> {
                val sep = kw["sep"]?.toString() ?: " "
                val end = kw["end"]?.toString() ?: "\n"
                stdout.append(pos.joinToString(sep) { pyStr(it) }).append(end)
                return null
            }
            "input" -> return readInput(pos.firstOrNull()?.let { pyStr(it) }.orEmpty())
            "len" -> return when (val x = pos.firstOrNull()) {
                is String -> x.length.toLong()
                is Collection<*> -> x.size.toLong()
                is Map<*, *> -> x.size.toLong()
                else -> error("len() unsupported on $x")
            }
            "range" -> {
                val start: Long; val stop: Long; val step: Long
                when (pos.size) {
                    1 -> { start = 0; stop = asLong(pos[0]); step = 1 }
                    2 -> { start = asLong(pos[0]); stop = asLong(pos[1]); step = 1 }
                    else -> { start = asLong(pos[0]); stop = asLong(pos[1]); step = asLong(pos[2]) }
                }
                if (step == 0L) error("range() step cannot be 0")
                val out = mutableListOf<Any?>()
                var k = start
                while ((if (step > 0) k < stop else k > stop) && out.size < 20_000) {
                    out.add(k); k += step
                }
                return out
            }
            "int" -> return when (val v = pos.firstOrNull()) {
                null -> 0L
                is Boolean -> if (v) 1L else 0L
                is Long -> v
                is Double -> v.toLong()
                is String -> v.trim().toLong()
                else -> v.toString().toLong()
            }
            "float" -> return asDouble(pos.firstOrNull() ?: 0.0)
            "str" -> return pyStr(pos.firstOrNull())
            "bool" -> return pyBool(pos.firstOrNull())
            "abs" -> {
                val v = pos.firstOrNull()
                return if (v is Long) abs(v) else abs(asDouble(v))
            }
            "round" -> {
                val d = asDouble(pos[0])
                return if (pos.size >= 2) {
                    val f = 10.0.pow(asLong(pos[1]).toDouble())
                    (d * f).roundToLong() / f
                } else d.roundToLong()
            }
            "sum" -> {
                val list = (pos[0] as List<*>)
                val start: Any? = pos.getOrNull(1) ?: 0L
                return list.fold(start) { acc, v -> pyAdd(acc, v) }
            }
            "min" -> {
                val items = if (pos.size == 1 && pos[0] is List<*>) pos[0] as List<*> else pos
                return items.minWithOrNull { a, b -> compareVals(a, b) }
            }
            "max" -> {
                val items = if (pos.size == 1 && pos[0] is List<*>) pos[0] as List<*> else pos
                return items.maxWithOrNull { a, b -> compareVals(a, b) }
            }
            "sorted" -> {
                val items = ((pos[0] as? List<*>) ?: (pos[0] as? String)?.map { it.toString() }.orEmpty())
                val rev = pyBool(kw["reverse"])
                val s = items.sortedWith { a, b -> compareVals(a, b) }
                return (if (rev) s.reversed() else s).toMutableList()
            }
            "reversed" -> return ((pos[0] as? List<*>) ?: (pos[0] as? String)?.map { it.toString() }.orEmpty()).reversed().toMutableList()
            "enumerate" -> {
                val start = asLong(pos.getOrNull(1) ?: 0L)
                return ((pos[0] as? List<*>) ?: (pos[0] as? String)?.map { it.toString() }.orEmpty())
                    .mapIndexed { idx, v -> listOf(start + idx, v) }.toMutableList()
            }
            "zip" -> {
                val a = pos[0] as List<*>; val b = pos[1] as List<*>
                return (0 until minOf(a.size, b.size)).map { listOf(a[it], b[it]) }.toMutableList()
            }
            "list" -> return when (val v = pos.firstOrNull()) {
                null -> mutableListOf<Any?>()
                is String -> v.map { it.toString() }.toMutableList()
                is Collection<*> -> v.toMutableList()
                is Map<*, *> -> v.keys.toMutableList()
                else -> mutableListOf(v)
            }
            "dict" -> return mutableMapOf<Any?, Any?>()
            "pow" -> return asDouble(pos[0]).pow(asDouble(pos[1]))
            "ord" -> return pos[0].toString().first().code.toLong()
            "chr" -> return asLong(pos[0]).toInt().toChar().toString()
            "all" -> return (pos[0] as List<*>).all { pyBool(it) }
            "any" -> return (pos[0] as List<*>).any { pyBool(it) }
            "type" -> return when (pos.firstOrNull()) {
                null -> "<class 'NoneType'>"
                is Boolean -> "<class 'bool'>"
                is Long -> "<class 'int'>"
                is Double -> "<class 'float'>"
                is String -> "<class 'str'>"
                is MutableList<*> -> "<class 'list'>"
                is List<*> -> "<class 'tuple'>"
                is Map<*, *> -> "<class 'dict'>"
                else -> "<class 'object'>"
            }
        }
        val fnObj = env[name] ?: globals[name] ?: error("Function '$name' is not defined (line $lineNo)")
        if (fnObj is Function1<*, *>) {
            return (fnObj as Function1<List<Any?>, Any?>).invoke(pos)
        }
        if (fnObj is PyFunc) {
            val callEnv = fnObj.closure.toMutableMap()
            fnObj.params.forEachIndexed { idx, (pName, defExpr) ->
                callEnv[pName] = when {
                    kw.containsKey(pName) -> kw[pName]
                    idx < pos.size -> pos[idx]
                    defExpr != null -> defExpr.toLongOrNull() ?: defExpr.toDoubleOrNull() ?: defExpr.trim('"', '\'')
                    else -> null
                }
            }
            return try {
                execFn(fnObj, callEnv); null
            } catch (r: ReturnSig) { r.value }
        }
        error("'$name' is not callable (line $lineNo)")
    }

    @Suppress("UNCHECKED_CAST")
    private fun callMethod(
        obj: Any?,
        name: String,
        pos: List<Any?>,
        kw: Map<String, Any?>,
        pyStr: (Any?) -> String,
        pyBool: (Any?) -> Boolean,
        lineNo: Int
    ): Any? {
        if (obj is Map<*, *> && obj.containsKey(name) && obj[name] is Function1<*, *>) {
            return (obj[name] as Function1<List<Any?>, Any?>).invoke(pos)
        }
        return when (obj) {
            is String -> when (name) {
                "upper" -> obj.uppercase()
                "lower" -> obj.lowercase()
                "strip" -> obj.trim()
                "split" -> (if (pos.isEmpty()) obj.trim().split(Regex("\\s+")).filter { it.isNotEmpty() } else obj.split(pos[0].toString())).toMutableList()
                "join" -> (pos[0] as List<*>).joinToString(obj) { pyStr(it) }
                "replace" -> obj.replace(pos[0].toString(), pos[1].toString())
                "startswith" -> obj.startsWith(pos[0].toString())
                "endswith" -> obj.endsWith(pos[0].toString())
                "find" -> obj.indexOf(pos[0].toString()).toLong()
                "count" -> obj.windowed(pos[0].toString().length.coerceAtLeast(1)).count { it == pos[0].toString() }.toLong()
                else -> error("Unknown str method '$name' (line $lineNo)")
            }
            is MutableList<*> -> {
                val ml = obj as MutableList<Any?>
                when (name) {
                    "append" -> { ml.add(pos[0]); null }
                    "pop" -> if (pos.isEmpty()) ml.removeAt(ml.lastIndex) else ml.removeAt(normIdx(asLong(pos[0]).toInt(), ml.size))
                    "extend" -> { ml.addAll(pos[0] as List<*>); null }
                    "insert" -> { ml.add(asLong(pos[0]).toInt().coerceIn(0, ml.size), pos[1]); null }
                    "remove" -> { ml.removeFirstOrNull(pos[0]); null }
                    "clear" -> { ml.clear(); null }
                    "reverse" -> { ml.reverse(); null }
                    "sort" -> { ml.sortWith { a, b -> compareVals(a, b) }; if (pyBool(kw["reverse"])) ml.reverse(); null }
                    "index" -> ml.indexOfFirst { pyEquals(it, pos[0]) }.toLong()
                    "count" -> ml.count { pyEquals(it, pos[0]) }.toLong()
                    else -> error("Unknown list method '$name' (line $lineNo)")
                }
            }
            is MutableMap<*, *> -> {
                val mm = obj as MutableMap<Any?, Any?>
                when (name) {
                    "keys" -> mm.keys.toMutableList()
                    "values" -> mm.values.toMutableList()
                    "items" -> mm.entries.map { listOf(it.key, it.value) }.toMutableList()
                    "get" -> mm[pos[0]] ?: pos.getOrNull(1)
                    "pop" -> mm.remove(pos[0]) ?: pos.getOrNull(1)
                    "clear" -> { mm.clear(); null }
                    else -> error("Unknown dict method '$name' (line $lineNo)")
                }
            }
            else -> error("Cannot call '.$name()' on line $lineNo")
        }
    }

    private fun MutableList<Any?>.removeFirstOrNull(v: Any?) {
        val idx = indexOfFirst { pyEquals(it, v) }
        if (idx >= 0) removeAt(idx)
    }

    private fun pyRepr(v: Any?): String = when (v) {
        is String -> "'$v'"
        null -> "None"
        true -> "True"
        false -> "False"
        is MutableList<*> -> "[" + v.joinToString(", ") { pyRepr(it) } + "]"
        is List<*> -> "(" + v.joinToString(", ") { pyRepr(it) } + ")"
        is MutableMap<*, *> -> "{" + v.entries.joinToString(", ") { "${pyRepr(it.key)}: ${pyRepr(it.value)}" } + "}"
        else -> v.toString()
    }

    private fun asDouble(v: Any?): Double = when (v) {
        is Double -> v
        is Long -> v.toDouble()
        is Int -> v.toDouble()
        is Boolean -> if (v) 1.0 else 0.0
        is String -> v.trim().toDouble()
        else -> error("Expected number, got $v")
    }

    private fun asLong(v: Any?): Long = when (v) {
        is Long -> v
        is Int -> v.toLong()
        is Double -> v.toLong()
        is Boolean -> if (v) 1L else 0L
        is String -> v.trim().toLong()
        else -> error("Expected integer, got $v")
    }

    private fun pyAdd(a: Any?, b: Any?): Any? = when {
        a is String || b is String -> "${a ?: "None"}${b ?: "None"}"
        a is List<*> && b is List<*> -> (a + b).toMutableList()
        a is Long && b is Long -> a + b
        else -> asDouble(a) + asDouble(b)
    }

    private fun pySub(a: Any?, b: Any?): Any? =
        if (a is Long && b is Long) a - b else asDouble(a) - asDouble(b)

    private fun pyMul(a: Any?, b: Any?): Any? = when {
        a is String && b is Long -> a.repeat(b.toInt().coerceIn(0, 10_000))
        a is Long && b is String -> b.repeat(a.toInt().coerceIn(0, 10_000))
        a is List<*> && b is Long -> List(b.toInt().coerceIn(0, 10_000)) { a }.flatten().toMutableList()
        a is Long && b is Long -> a * b
        else -> asDouble(a) * asDouble(b)
    }

    private fun pyMod(a: Any?, b: Any?): Any? =
        if (a is Long && b is Long) ((a % b) + b) % b else ((asDouble(a) % asDouble(b)) + asDouble(b)) % asDouble(b)

    private fun pyEquals(a: Any?, b: Any?): Boolean = when {
        a == null && b == null -> true
        a == null || b == null -> false
        (a is Long || a is Double) && (b is Long || b is Double) -> asDouble(a) == asDouble(b)
        else -> a == b
    }

    private fun compareVals(a: Any?, b: Any?): Int = when {
        (a is Long || a is Double) && (b is Long || b is Double) -> asDouble(a).compareTo(asDouble(b))
        a is String && b is String -> a.compareTo(b)
        else -> a.toString().compareTo(b.toString())
    }

    private fun containsVal(container: Any?, item: Any?): Boolean = when (container) {
        is String -> container.contains(item.toString())
        is List<*> -> container.any { pyEquals(it, item) }
        is Map<*, *> -> container.keys.any { pyEquals(it, item) }
        else -> false
    }

    private fun normIdx(idx: Int, size: Int): Int = if (idx < 0) size + idx else idx

    private fun indexGet(obj: Any?, key: Any?, lineNo: Int): Any? = when (obj) {
        is List<*> -> obj[normIdx(asLong(key).toInt(), obj.size)]
        is String -> obj[normIdx(asLong(key).toInt(), obj.length)].toString()
        is Map<*, *> -> if (obj.containsKey(key)) obj[key] else error("KeyError: $key (line $lineNo)")
        else -> error("Object not subscriptable (line $lineNo)")
    }

    private fun sliceObj(obj: Any?, st: Int?, en: Int?, step: Int): Any? {
        val list = when (obj) {
            is String -> obj.map { it.toString() }
            is List<*> -> obj
            else -> error("Cannot slice $obj")
        }
        val n = list.size
        val out = mutableListOf<Any?>()
        if (step > 0) {
            val s = normIdx(st ?: 0, n).coerceIn(0, n)
            val e = normIdx(en ?: n, n).coerceIn(0, n)
            var i = s; while (i < e) { out.add(list[i]); i += step }
        } else {
            val s = normIdx(st ?: (n - 1), n).coerceIn(-1, n - 1)
            val e = normIdx(en ?: (-n - 1), n).coerceIn(-1, n - 1)
            var i = s; while (i > e) { if (i in 0 until n) out.add(list[i]); i += step }
        }
        return if (obj is String) out.joinToString("") else out
    }

    // -----------------------------------------------------------------
    // Lightweight Scanner Utilities
    // -----------------------------------------------------------------
    private fun stripInlineComment(raw: String): String {
        var inS = false; var inD = false; var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (c == '#' && !inS && !inD) return raw.substring(0, i)
            i++
        }
        return raw
    }

    private fun isIdent(s: String): Boolean = s.isNotEmpty() && (s[0].isLetter() || s[0] == '_') && s.all { it.isLetterOrDigit() || it == '_' }

    private fun isQuotedString(s: String): Boolean {
        if (s.length < 2) return false
        val q = s[0]
        if (q != '"' && q != '\'') return false
        if (s.last() != q) return false
        var i = 1
        while (i < s.lastIndex) {
            if (s[i] == '\\') { i += 2; continue }
            if (s[i] == q) return false
            i++
        }
        return true
    }

    private fun unescapeChar(c: Char): Char = when (c) {
        'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; '\\' -> '\\'; '\'' -> '\''; '"' -> '"'; else -> c
    }

    private fun unescapeString(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) { sb.append(unescapeChar(s[i + 1])); i += 2 }
            else { sb.append(s[i]); i++ }
        }
        return sb.toString()
    }

    private fun findMatchingBracket(s: String, start: Int, open: Char, close: Char): Int {
        var depth = 0; var inS = false; var inD = false; var i = start
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c == open) depth++
                else if (c == close) { depth--; if (depth == 0) return i }
            }
            i++
        }
        return -1
    }

    private fun splitTopLevelComma(s: String): List<String> {
        val out = mutableListOf<String>()
        var depth = 0; var inS = false; var inD = false; var start = 0; var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c in "([{") depth++
                else if (c in ")]}") depth--
                else if (c == ',' && depth == 0) { out.add(s.substring(start, i).trim()); start = i + 1 }
            }
            i++
        }
        out.add(s.substring(start).trim())
        return out
    }

    private fun findTopLevelChar(s: String, target: Char): Int {
        var depth = 0; var inS = false; var inD = false; var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c in "([{") depth++
                else if (c in ")]}") depth--
                else if (c == target && depth == 0) return i
            }
            i++
        }
        return -1
    }

    private fun findLastTopLevelDot(s: String): Int {
        var depth = 0; var inS = false; var inD = false; var found = -1; var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c in "([{") depth++
                else if (c in ")]}") depth--
                else if (c == '.' && depth == 0) found = i
            }
            i++
        }
        return found
    }

    private fun findTopLevelStr(s: String, op: String): Int {
        var depth = 0; var inS = false; var inD = false; var i = 0
        while (i <= s.length - op.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c in "([{") depth++
                else if (c in ")]}") depth--
                else if (depth == 0 && s.startsWith(op, i)) return i
            }
            i++
        }
        return -1
    }

    private fun findTopLevelAssign(s: String): Int {
        var depth = 0; var inS = false; var inD = false; var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c in "([{") depth++
                else if (c in ")]}") depth--
                else if (c == '=' && depth == 0) {
                    val prev = if (i > 0) s[i - 1] else ' '
                    val next = if (i + 1 < s.length) s[i + 1] else ' '
                    if (prev !in "<>!=+-*/%" && next != '=') return i
                }
            }
            i++
        }
        return -1
    }

    private fun findTopLevelKeyword(s: String, kw: String): Int {
        var depth = 0; var inS = false; var inD = false; var i = 0
        while (i <= s.length - kw.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c in "([{") depth++
                else if (c in ")]}") depth--
                else if (depth == 0 && s.startsWith(kw, i)) {
                    val prevOk = i == 0 || !s[i - 1].isLetterOrDigit() && s[i - 1] != '_'
                    val nextOk = i + kw.length >= s.length || !s[i + kw.length].isLetterOrDigit() && s[i + kw.length] != '_'
                    if (prevOk && nextOk) return i
                }
            }
            i++
        }
        return -1
    }

    private fun splitTopLevelKeyword(s: String, kw: String): List<String> {
        val out = mutableListOf<String>()
        var depth = 0; var inS = false; var inD = false; var start = 0; var i = 0
        while (i <= s.length - kw.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c in "([{") depth++
                else if (c in ")]}") depth--
                else if (depth == 0 && s.startsWith(kw, i)) {
                    val prevOk = i > 0 && s[i - 1].isWhitespace()
                    val nextOk = i + kw.length < s.length && s[i + kw.length].isWhitespace()
                    if (prevOk && nextOk) {
                        out.add(s.substring(start, i).trim())
                        i += kw.length; start = i; continue
                    }
                }
            }
            i++
        }
        out.add(s.substring(start).trim())
        return out
    }

    private fun splitComparison(s: String, ops: List<String>): Pair<List<String>, List<String>>? {
        val operands = mutableListOf<String>()
        val foundOps = mutableListOf<String>()
        var depth = 0; var inS = false; var inD = false; var start = 0; var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) { i += 2; continue }
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                if (c in "([{") depth++
                else if (c in ")]}") depth--
                else if (depth == 0) {
                    val match = ops.firstOrNull { op ->
                        s.startsWith(op, i) && (
                            if (op[0].isLetter()) {
                                val pOk = i > 0 && s[i - 1].isWhitespace()
                                val nOk = i + op.length < s.length && s[i + op.length].isWhitespace()
                                pOk && nOk
                            } else true
                        )
                    }
                    if (match != null) {
                        operands.add(s.substring(start, i).trim())
                        foundOps.add(match)
                        i += match.length; start = i; continue
                    }
                }
            }
            i++
        }
        if (foundOps.isEmpty()) return null
        operands.add(s.substring(start).trim())
        return operands to foundOps
    }

    private fun splitBinaryRight(s: String, ops: List<String>): Triple<String, String, String>? {
        var depth = 0; var inS = false; var inD = false; var i = s.lastIndex
        while (i >= 1) {
            val c = s[i]
            if (c == '\'' && !inD && (i == 0 || s[i - 1] != '\\')) inS = !inS
            else if (c == '"' && !inS && (i == 0 || s[i - 1] != '\\')) inD = !inD
            else if (!inS && !inD) {
                if (c in ")]}") depth++
                else if (c in "([{") depth--
                else if (depth == 0) {
                    for (op in ops) {
                        val st = i - op.length + 1
                        if (st > 0 && s.startsWith(op, st)) {
                            val prev = s[st - 1]
                            if (prev in "+-*/%(,[{=<>!") continue
                            if (op == "*" && (s.getOrNull(st - 1) == '*' || s.getOrNull(st + 1) == '*')) continue
                            if (op == "/" && (s.getOrNull(st - 1) == '/' || s.getOrNull(st + 1) == '/')) continue
                            if ((op == "+" || op == "-") && (prev == 'e' || prev == 'E') && st >= 2 && s[st - 2].isDigit()) continue
                            return Triple(s.substring(0, st).trim(), op, s.substring(st + op.length).trim())
                        }
                    }
                }
            }
            i--
        }
        return null
    }

    private fun splitBinaryLeft(s: String, op: String): Pair<String, String>? {
        val idx = findTopLevelStr(s, op)
        if (idx <= 0) return null
        return s.substring(0, idx).trim() to s.substring(idx + op.length).trim()
    }

    private fun parsePostfix(s: String): Triple<String, String, String>? {
        if (s.endsWith(")")) {
            var depth = 0; var inS = false; var inD = false
            for (i in s.lastIndex downTo 0) {
                val c = s[i]
                if (c == '\'' && !inD && (i == 0 || s[i - 1] != '\\')) inS = !inS
                else if (c == '"' && !inS && (i == 0 || s[i - 1] != '\\')) inD = !inD
                else if (!inS && !inD) {
                    if (c == ')') depth++
                    else if (c == '(') {
                        depth--
                        if (depth == 0) {
                            if (i == 0) return null
                            return Triple(s.substring(0, i), "call", s.substring(i + 1, s.lastIndex))
                        }
                    }
                }
            }
        }
        if (s.endsWith("]")) {
            var depth = 0; var inS = false; var inD = false
            for (i in s.lastIndex downTo 0) {
                val c = s[i]
                if (c == '\'' && !inD && (i == 0 || s[i - 1] != '\\')) inS = !inS
                else if (c == '"' && !inS && (i == 0 || s[i - 1] != '\\')) inD = !inD
                else if (!inS && !inD) {
                    if (c == ']') depth++
                    else if (c == '[') {
                        depth--
                        if (depth == 0) {
                            if (i == 0) return null
                            return Triple(s.substring(0, i), "index", s.substring(i + 1, s.lastIndex))
                        }
                    }
                }
            }
        }
        val dot = findLastTopLevelDot(s)
        if (dot > 0) {
            val attr = s.substring(dot + 1).trim()
            if (isIdent(attr)) return Triple(s.substring(0, dot), "attr", attr)
        }
        return null
    }
}
