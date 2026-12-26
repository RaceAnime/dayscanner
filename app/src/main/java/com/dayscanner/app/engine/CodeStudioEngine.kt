package com.dayscanner.app.engine

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class CodeLanguage(
    val id: String,
    val label: String,
    val ext: String,
    val accentHex: String,
    val canRunOffline: Boolean,
    val runHint: String,
    val template: String
) {
    PYTHON(
        id = "python",
        label = "Python",
        ext = "py",
        accentHex = "#0284C7",
        canRunOffline = true,
        runHint = "Offline Python 3 core interpreter",
        template = """# Dayscanner Code Studio — Python
import math

def fib(n):
    if n <= 1:
        return n
    return fib(n - 1) + fib(n - 2)

nums = [fib(i) for i in range(10)]
print("Fibonacci:", nums)
print("sqrt(144) =", math.sqrt(144))
"""
    ),
    JAVASCRIPT(
        id = "javascript",
        label = "JS",
        ext = "js",
        accentHex = "#D97706",
        canRunOffline = true,
        runHint = "Offline ES6+ JS sandbox",
        template = """// Dayscanner Code Studio — JavaScript
const greet = (name) => `Hello, ${'$'}{name}!`;
console.log(greet("Dayscanner"));

const squares = [1, 2, 3, 4, 5].map(x => x * x);
console.log("Squares:", squares);
console.log("Sum:", squares.reduce((a, b) => a + b, 0));
"""
    ),
    HTML(
        id = "html",
        label = "HTML",
        ext = "html",
        accentHex = "#EA580C",
        canRunOffline = true,
        runHint = "Live offline HTML/CSS/JS preview",
        template = """<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <style>
    body { font-family: sans-serif; padding: 20px; background: #ecf9fc; color: #083344; }
    .card { background: #fff; border-radius: 16px; padding: 18px; box-shadow: 0 6px 20px #00899d22; }
    button { background: #00899d; color: #fff; border: 0; padding: 10px 16px; border-radius: 10px; font-weight: bold; }
  </style>
</head>
<body>
  <div class="card">
    <h2>Hello from Dayscanner!</h2>
    <p id="msg">Tap the button to test live JS.</p>
    <button onclick="document.getElementById('msg').textContent = 'Clicked at ' + new Date().toLocaleTimeString()">Tap Me</button>
  </div>
</body>
</html>
"""
    ),
    SQL(
        id = "sql",
        label = "SQL",
        ext = "sql",
        accentHex = "#0D9488",
        canRunOffline = true,
        runHint = "Offline in-memory SQLite engine",
        template = """-- Dayscanner Code Studio — SQLite
CREATE TABLE students (id INTEGER PRIMARY KEY, name TEXT, score INT);
INSERT INTO students VALUES (1, 'Aarav', 92);
INSERT INTO students VALUES (2, 'Diya', 87);
INSERT INTO students VALUES (3, 'Kabir', 96);

SELECT name, score FROM students WHERE score >= 90 ORDER BY score DESC;
"""
    ),
    JSON(
        id = "json",
        label = "JSON",
        ext = "json",
        accentHex = "#4F46E5",
        canRunOffline = true,
        runHint = "Validate & pretty-print JSON",
        template = """{
  "app": "Dayscanner",
  "offline": true,
  "features": ["Scanner", "PDF", "eBooks", "Code Studio"],
  "version": 5.3
}
"""
    ),
    C(
        id = "c",
        label = "C",
        ext = "c",
        accentHex = "#2563EB",
        canRunOffline = false,
        runHint = "Edit & export to Termux / gcc",
        template = """#include <stdio.h>

int main() {
    printf("Hello from C in Dayscanner!\\n");
    for (int i = 1; i <= 5; i++) {
        printf("%d^2 = %d\\n", i, i * i);
    }
    return 0;
}
"""
    ),
    CPP(
        id = "cpp",
        label = "C++",
        ext = "cpp",
        accentHex = "#1D4ED8",
        canRunOffline = false,
        runHint = "Edit & export to Termux / g++",
        template = """#include <iostream>
#include <vector>
using namespace std;

int main() {
    vector<int> v = {10, 20, 30, 40};
    int sum = 0;
    for (int x : v) sum += x;
    cout << "Sum = " << sum << endl;
    return 0;
}
"""
    ),
    JAVA(
        id = "java",
        label = "Java",
        ext = "java",
        accentHex = "#DC2626",
        canRunOffline = false,
        runHint = "Edit & export to Termux / javac",
        template = """public class Main {
    public static void main(String[] args) {
        System.out.println("Hello from Java in Dayscanner!");
        int fact = 1;
        for (int i = 1; i <= 5; i++) fact *= i;
        System.out.println("5! = " + fact);
    }
}
"""
    ),
    KOTLIN(
        id = "kotlin",
        label = "Kotlin",
        ext = "kt",
        accentHex = "#7C3AED",
        canRunOffline = false,
        runHint = "Edit & export to Termux / kotlinc",
        template = """fun main() {
    val items = listOf("Scan", "Edit", "Read", "Code")
    items.forEachIndexed { i, item ->
        println("${'$'}{i + 1}. ${'$'}item")
    }
}
"""
    ),
    BASH(
        id = "bash",
        label = "Shell",
        ext = "sh",
        accentHex = "#059669",
        canRunOffline = false,
        runHint = "Edit & export to Termux / sh",
        template = """#!/bin/sh
echo "Hello from Dayscanner Shell!"
for i in 1 2 3 4 5; do
  echo "Step ${'$'}i"
done
"""
    );

    companion object {
        fun fromId(id: String): CodeLanguage = entries.firstOrNull { it.id == id } ?: PYTHON
        fun fromFileName(name: String): CodeLanguage {
            val ext = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { it.ext == ext } ?: when (ext) {
                "htm" -> HTML
                "cc", "cxx", "hpp", "h" -> CPP
                "mjs", "cjs", "ts" -> JAVASCRIPT
                "zsh" -> BASH
                "kts" -> KOTLIN
                else -> PYTHON
            }
        }
    }
}

data class CodeFile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val language: CodeLanguage,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class CodeRunResult(
    val output: String,
    val error: String = "",
    val elapsedMs: Long = 0L,
    val isInfo: Boolean = false
)

class CodeRepository(context: Context) {
    private val dir = File(context.filesDir, "code_studio").apply { mkdirs() }
    private val storeFile = File(dir, "files.json")

    fun loadFiles(): List<CodeFile> {
        val loaded = runCatching {
            if (!storeFile.exists()) return@runCatching emptyList()
            val arr = JSONArray(storeFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                CodeFile(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", "main.py"),
                    language = CodeLanguage.fromId(o.optString("lang", "python")),
                    content = o.optString("content", ""),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
        if (loaded.isNotEmpty()) return loaded
        val starters = listOf(
            CodeFile(name = "hello.py", language = CodeLanguage.PYTHON, content = CodeLanguage.PYTHON.template),
            CodeFile(name = "app.js", language = CodeLanguage.JAVASCRIPT, content = CodeLanguage.JAVASCRIPT.template),
            CodeFile(name = "page.html", language = CodeLanguage.HTML, content = CodeLanguage.HTML.template),
            CodeFile(name = "query.sql", language = CodeLanguage.SQL, content = CodeLanguage.SQL.template),
            CodeFile(name = "main.c", language = CodeLanguage.C, content = CodeLanguage.C.template),
            CodeFile(name = "Main.java", language = CodeLanguage.JAVA, content = CodeLanguage.JAVA.template)
        )
        saveFiles(starters)
        return starters
    }

    fun saveFiles(files: List<CodeFile>) {
        runCatching {
            val arr = JSONArray()
            files.forEach { f ->
                arr.put(
                    JSONObject()
                        .put("id", f.id)
                        .put("name", f.name)
                        .put("lang", f.language.id)
                        .put("content", f.content)
                        .put("updatedAt", f.updatedAt)
                )
            }
            storeFile.writeText(arr.toString(), Charsets.UTF_8)
        }
    }
}

object CodeRunner {
    fun runSqlOffline(sql: String): CodeRunResult {
        val start = System.currentTimeMillis()
        var db: SQLiteDatabase? = null
        return try {
            db = SQLiteDatabase.create(null)
            val statements = splitSqlStatements(sql)
            val out = StringBuilder()
            var queries = 0
            for (rawStmt in statements) {
                val stmt = rawStmt.trim()
                if (stmt.isEmpty()) continue
                queries++
                val upper = stmt.uppercase()
                if (upper.startsWith("SELECT") || upper.startsWith("PRAGMA") || upper.startsWith("WITH") || upper.startsWith("EXPLAIN")) {
                    db.rawQuery(stmt, null).use { c ->
                        val cols = c.columnNames
                        val rows = mutableListOf<List<String>>()
                        var count = 0
                        while (c.moveToNext() && count < 200) {
                            rows.add((cols.indices).map { i ->
                                if (c.isNull(i)) "NULL" else c.getString(i).orEmpty()
                            })
                            count++
                        }
                        if (cols.isNotEmpty()) {
                            val widths = cols.indices.map { i ->
                                maxOf(cols[i].length, rows.maxOfOrNull { it[i].length } ?: 0).coerceAtMost(28)
                            }
                            fun fmtRow(r: List<String>) = r.indices.joinToString(" | ") { i ->
                                r[i].take(28).padEnd(widths[i])
                            }
                            out.append(fmtRow(cols.toList())).append("\n")
                            out.append(widths.joinToString("-+-") { "-".repeat(it) }).append("\n")
                            rows.forEach { out.append(fmtRow(it)).append("\n") }
                            out.append("(${rows.size} row${if (rows.size == 1) "" else "s"})\n\n")
                        }
                    }
                } else {
                    db.execSQL(stmt)
                    out.append("OK: ").append(stmt.lines().first().take(60)).append("\n")
                }
            }
            if (queries == 0) out.append("No SQL statements to run.")
            CodeRunResult(out.toString().trimEnd(), "", System.currentTimeMillis() - start)
        } catch (e: Exception) {
            CodeRunResult("", e.localizedMessage ?: "SQL error", System.currentTimeMillis() - start)
        } finally {
            runCatching { db?.close() }
        }
    }

    private fun splitSqlStatements(sql: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < sql.length) {
            val ch = sql[i]
            if (!inSingle && !inDouble && ch == '-' && i + 1 < sql.length && sql[i + 1] == '-') {
                while (i < sql.length && sql[i] != '\n') i++
                continue
            }
            if (ch == '\'' && !inDouble) inSingle = !inSingle
            else if (ch == '"' && !inSingle) inDouble = !inDouble
            if (ch == ';' && !inSingle && !inDouble) {
                out.add(cur.toString()); cur.setLength(0)
            } else {
                cur.append(ch)
            }
            i++
        }
        if (cur.isNotBlank()) out.add(cur.toString())
        return out
    }

    fun validateJson(raw: String): CodeRunResult {
        val start = System.currentTimeMillis()
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return CodeRunResult("", "Empty JSON input", 0L)
        return try {
            val pretty = when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> error("JSON must start with '{' or '['")
            }
            CodeRunResult("Valid JSON!\n\n$pretty", "", System.currentTimeMillis() - start)
        } catch (e: Exception) {
            CodeRunResult("", "Invalid JSON: ${e.localizedMessage}", System.currentTimeMillis() - start)
        }
    }
}

object SyntaxHighlighter {
    private val KEYWORDS = mapOf(
        CodeLanguage.PYTHON to setOf("def", "return", "if", "elif", "else", "for", "in", "while", "break", "continue", "pass", "import", "from", "as", "class", "and", "or", "not", "True", "False", "None", "try", "except", "finally", "with", "lambda", "yield", "global", "assert"),
        CodeLanguage.JAVASCRIPT to setOf("const", "let", "var", "function", "return", "if", "else", "for", "while", "do", "switch", "case", "break", "continue", "new", "class", "extends", "import", "export", "from", "true", "false", "null", "undefined", "try", "catch", "finally", "async", "await", "throw", "typeof", "this"),
        CodeLanguage.C to setOf("int", "float", "double", "char", "void", "long", "short", "unsigned", "signed", "struct", "typedef", "const", "static", "return", "if", "else", "for", "while", "do", "switch", "case", "break", "continue", "default", "sizeof", "NULL", "enum", "union"),
        CodeLanguage.CPP to setOf("int", "float", "double", "char", "void", "bool", "auto", "long", "short", "unsigned", "class", "struct", "public", "private", "protected", "namespace", "using", "template", "typename", "const", "static", "return", "if", "else", "for", "while", "do", "switch", "case", "break", "continue", "new", "delete", "true", "false", "nullptr", "try", "catch", "throw", "virtual", "override", "vector", "string", "cout", "cin", "endl"),
        CodeLanguage.JAVA to setOf("public", "private", "protected", "class", "interface", "extends", "implements", "static", "final", "void", "int", "long", "double", "float", "boolean", "char", "byte", "short", "return", "if", "else", "for", "while", "do", "switch", "case", "break", "continue", "new", "this", "super", "try", "catch", "finally", "throw", "throws", "true", "false", "null", "import", "package", "String", "System"),
        CodeLanguage.KOTLIN to setOf("fun", "val", "var", "class", "object", "interface", "data", "sealed", "enum", "override", "open", "private", "public", "internal", "return", "if", "else", "when", "for", "in", "while", "do", "break", "continue", "try", "catch", "finally", "throw", "true", "false", "null", "package", "import", "is", "as", "this", "super", "companion"),
        CodeLanguage.SQL to setOf("SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "CREATE", "TABLE", "DROP", "ALTER", "INDEX", "PRIMARY", "KEY", "INTEGER", "INT", "TEXT", "REAL", "BLOB", "NULL", "NOT", "AND", "OR", "ORDER", "BY", "ASC", "DESC", "GROUP", "HAVING", "LIMIT", "JOIN", "LEFT", "RIGHT", "INNER", "ON", "AS", "DISTINCT", "COUNT", "SUM", "AVG", "MIN", "MAX", "PRAGMA", "WITH", "UNION"),
        CodeLanguage.BASH to setOf("if", "then", "elif", "else", "fi", "for", "in", "do", "done", "while", "case", "esac", "function", "return", "exit", "export", "local", "echo", "read", "cd", "ls", "grep", "sed", "awk", "cat", "mkdir", "rm", "cp", "mv", "chmod", "true", "false"),
        CodeLanguage.JSON to setOf("true", "false", "null"),
        CodeLanguage.HTML to emptySet()
    )

    fun highlight(code: String, lang: CodeLanguage, isDark: Boolean): AnnotatedString {
        val kwColor = if (isDark) Color(0xFF38BDF8) else Color(0xFF0369A1)
        val strColor = if (isDark) Color(0xFF86EFAC) else Color(0xFF0F766E)
        val cmtColor = if (isDark) Color(0xFF64748B) else Color(0xFF7B93A0)
        val numColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
        val dirColor = if (isDark) Color(0xFFC084FC) else Color(0xFF7C3AED)
        val tagColor = if (isDark) Color(0xFFFB7185) else Color(0xFFBE123C)
        val kwSet = KEYWORDS[lang].orEmpty()
        val isSql = lang == CodeLanguage.SQL

        return buildAnnotatedString {
            append(code)
            val n = code.length
            var i = 0
            while (i < n) {
                val ch = code[i]
                // Single-line comments
                if (((lang == CodeLanguage.PYTHON || lang == CodeLanguage.BASH) && ch == '#') ||
                    ((lang == CodeLanguage.C || lang == CodeLanguage.CPP || lang == CodeLanguage.JAVA || lang == CodeLanguage.KOTLIN || lang == CodeLanguage.JAVASCRIPT) && ch == '/' && i + 1 < n && code[i + 1] == '/') ||
                    (isSql && ch == '-' && i + 1 < n && code[i + 1] == '-')
                ) {
                    val start = i
                    while (i < n && code[i] != '\n') i++
                    addStyle(SpanStyle(color = cmtColor), start, i)
                    continue
                }
                // Block comments
                if ((lang == CodeLanguage.C || lang == CodeLanguage.CPP || lang == CodeLanguage.JAVA || lang == CodeLanguage.KOTLIN || lang == CodeLanguage.JAVASCRIPT) && ch == '/' && i + 1 < n && code[i + 1] == '*') {
                    val start = i
                    val end = code.indexOf("*/", i + 2)
                    i = if (end == -1) n else end + 2
                    addStyle(SpanStyle(color = cmtColor), start, i)
                    continue
                }
                // HTML comments & tags
                if (lang == CodeLanguage.HTML && ch == '<') {
                    if (code.startsWith("<!--", i)) {
                        val end = code.indexOf("-->", i + 4)
                        val stop = if (end == -1) n else end + 3
                        addStyle(SpanStyle(color = cmtColor), i, stop)
                        i = stop; continue
                    }
                    val start = i
                    i++
                    if (i < n && code[i] == '/') i++
                    while (i < n && (code[i].isLetterOrDigit() || code[i] == '-' || code[i] == '!')) i++
                    addStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.SemiBold), start, i)
                    continue
                }
                // Preprocessor / annotations
                if (((lang == CodeLanguage.C || lang == CodeLanguage.CPP) && ch == '#') ||
                    ((lang == CodeLanguage.JAVA || lang == CodeLanguage.KOTLIN || lang == CodeLanguage.PYTHON) && ch == '@')
                ) {
                    val start = i; i++
                    while (i < n && (code[i].isLetterOrDigit() || code[i] == '_')) i++
                    addStyle(SpanStyle(color = dirColor, fontWeight = FontWeight.Medium), start, i)
                    continue
                }
                // Strings
                if (ch == '"' || ch == '\'' || (lang == CodeLanguage.JAVASCRIPT && ch == '`')) {
                    val q = ch
                    val start = i; i++
                    while (i < n && code[i] != q) {
                        if (code[i] == '\\' && i + 1 < n) i += 2 else i++
                    }
                    if (i < n) i++
                    addStyle(SpanStyle(color = strColor), start, i)
                    continue
                }
                // Numbers
                if (ch.isDigit() && (i == 0 || !code[i - 1].isLetterOrDigit() && code[i - 1] != '_')) {
                    val start = i; i++
                    while (i < n && (code[i].isLetterOrDigit() || code[i] == '.')) i++
                    addStyle(SpanStyle(color = numColor), start, i)
                    continue
                }
                // Identifiers / keywords
                if (ch.isLetter() || ch == '_') {
                    val start = i; i++
                    while (i < n && (code[i].isLetterOrDigit() || code[i] == '_')) i++
                    val word = code.substring(start, i)
                    if (word in kwSet || (isSql && word.uppercase() in kwSet)) {
                        addStyle(SpanStyle(color = kwColor, fontWeight = FontWeight.SemiBold), start, i)
                    }
                    continue
                }
                i++
            }
        }
    }
}
