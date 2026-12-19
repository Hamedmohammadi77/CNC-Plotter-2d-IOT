package com.plotter.engine

import kotlin.math.cos
import kotlin.math.sin

/**
 * Compact embedded single-line vector stroke font (pure JVM, ZERO TTF / asset files).
 * Grid: x in [0..width], y in [0..9], baseline = 2.0, x-height = 6.0, cap-height = 9.0, descender = 0.0.
 * Covers A-Z, a-z, 0-9, punctuation, Greek & circuit-engineering symbols.
 */
object HersheyStrokeFont {
    private const val BASELINE = 2f
    private const val CAP_HEIGHT = 7f // (9 - 2)

    data class GlyphDef(val advance: Float, val strokes: List<List<Pair<Float, Float>>>)

    private fun parse(advance: Float, spec: String): GlyphDef {
        if (spec.isBlank()) return GlyphDef(advance, emptyList())
        val strokes = spec.split('|').mapNotNull { part ->
            val pts = part.trim().split(' ').mapNotNull { tok ->
                val comma = tok.indexOf(',')
                if (comma <= 0) null
                else {
                    val x = tok.substring(0, comma).toFloatOrNull()
                    val y = tok.substring(comma + 1).toFloatOrNull()
                    if (x != null && y != null) x to y else null
                }
            }
            if (pts.size >= 2) pts else null
        }
        return GlyphDef(advance, strokes)
    }

    private val glyphs: Map<Char, GlyphDef> = buildMap {
        put(' ', parse(4.0f, ""))
        // Uppercase A-Z
        put('A', parse(6.4f, "0,2 2.8,9 5.6,2|1.1,4.6 4.5,4.6"))
        put('B', parse(6.2f, "0.6,2 0.6,9 3.8,9 4.8,8.3 4.8,6.7 3.8,5.8 0.6,5.8|3.8,5.8 5.2,5 5.2,3 3.8,2 0.6,2"))
        put('C', parse(6.2f, "5.2,7.8 4,9 2,9 0.7,7.5 0.7,3.5 2,2 4,2 5.2,3.2"))
        put('D', parse(6.3f, "0.6,2 0.6,9 3.3,9 5,7.4 5,3.6 3.3,2 0.6,2"))
        put('E', parse(5.6f, "4.8,9 0.7,9 0.7,2 4.8,2|0.7,5.7 3.9,5.7"))
        put('F', parse(5.4f, "4.6,9 0.7,9 0.7,2|0.7,5.7 3.7,5.7"))
        put('G', parse(6.4f, "5.2,7.8 4,9 2,9 0.7,7.5 0.7,3.5 2,2 4,2 5.2,3.2 5.2,5.3 3.2,5.3"))
        put('H', parse(6.3f, "0.7,9 0.7,2|5.1,9 5.1,2|0.7,5.6 5.1,5.6"))
        put('I', parse(3.6f, "0.8,9 2.8,9|1.8,9 1.8,2|0.8,2 2.8,2"))
        put('J', parse(5.2f, "4.2,9 4.2,3.4 3.2,2 1.6,2 0.7,3.2"))
        put('K', parse(6.0f, "0.7,9 0.7,2|5,9 0.7,4.8|2.2,6.1 5.1,2"))
        put('L', parse(5.3f, "0.7,9 0.7,2 4.6,2"))
        put('M', parse(7.0f, "0.6,2 0.6,9 3.3,4.2 6,9 6,2"))
        put('N', parse(6.3f, "0.7,2 0.7,9 5.1,2 5.1,9"))
        put('O', parse(6.6f, "2,9 4.2,9 5.5,7.4 5.5,3.6 4.2,2 2,2 0.7,3.6 0.7,7.4 2,9"))
        put('P', parse(6.0f, "0.7,2 0.7,9 3.9,9 5,8 5,6.4 3.9,5.4 0.7,5.4"))
        put('Q', parse(6.6f, "2,9 4.2,9 5.5,7.4 5.5,3.6 4.2,2 2,2 0.7,3.6 0.7,7.4 2,9|3.5,3.5 5.6,1.6"))
        put('R', parse(6.2f, "0.7,2 0.7,9 3.8,9 5,8 5,6.5 3.8,5.5 0.7,5.5|3.1,5.5 5.2,2"))
        put('S', parse(5.9f, "4.9,8 3.8,9 1.8,9 0.7,7.8 0.7,6.6 1.8,5.7 3.9,5.3 5,4.4 5,3.1 3.8,2 1.8,2 0.7,3.1"))
        put('T', parse(5.8f, "0.3,9 5.3,9|2.8,9 2.8,2"))
        put('U', parse(6.3f, "0.7,9 0.7,3.6 2,2 3.8,2 5.1,3.6 5.1,9"))
        put('V', parse(6.2f, "0.4,9 2.9,2 5.4,9"))
        put('W', parse(7.6f, "0.4,9 1.8,2 3.5,6.2 5.2,2 6.6,9"))
        put('X', parse(6.0f, "0.6,9 5.2,2|5.2,9 0.6,2"))
        put('Y', parse(5.9f, "0.5,9 2.8,5.4 5.1,9|2.8,5.4 2.8,2"))
        put('Z', parse(5.8f, "0.6,9 5,9 0.6,2 5,2"))

        // Lowercase a-z
        put('a', parse(5.3f, "1.1,5.9 2.4,6.7 3.8,6.7 4.6,5.8 4.6,2|4.6,4.7 1.8,4.7 0.7,3.8 0.7,2.8 1.8,2 3.6,2 4.6,3"))
        put('b', parse(5.5f, "0.8,9 0.8,2|0.8,5.5 2,6.6 3.5,6.6 4.7,5.4 4.7,3.3 3.5,2 2,2 0.8,3.1"))
        put('c', parse(5.0f, "4.3,5.6 3.2,6.6 1.8,6.6 0.7,5.4 0.7,3.2 1.8,2 3.2,2 4.3,3"))
        put('d', parse(5.5f, "4.6,9 4.6,2|4.6,5.5 3.4,6.6 1.9,6.6 0.7,5.4 0.7,3.3 1.9,2 3.4,2 4.6,3.1"))
        put('e', parse(5.3f, "0.7,4.3 4.6,4.3 4.6,5.4 3.4,6.6 1.9,6.6 0.7,5.4 0.7,3.2 1.9,2 3.6,2 4.5,2.7"))
        put('f', parse(4.0f, "3.5,8.6 2.7,9 1.8,8.4 1.6,7.3 1.6,2|0.5,6.3 3.1,6.3"))
        put('g', parse(5.5f, "4.6,6.6 4.6,1.2 3.5,0 1.9,0 0.9,0.7|4.6,5.5 3.4,6.6 1.9,6.6 0.7,5.4 0.7,3.3 1.9,2 3.4,2 4.6,3.1"))
        put('h', parse(5.4f, "0.8,9 0.8,2|0.8,5.3 2.1,6.6 3.5,6.6 4.5,5.6 4.5,2"))
        put('i', parse(2.8f, "1.4,8.6 1.4,8.2|1.4,6.6 1.4,2"))
        put('j', parse(3.3f, "2.2,8.6 2.2,8.2|2.2,6.6 2.2,1.1 1.3,0.1 0.4,0.4"))
        put('k', parse(5.0f, "0.8,9 0.8,2|4.2,6.4 0.8,3.6|2.2,4.7 4.4,2"))
        put('l', parse(2.9f, "1.2,9 1.2,2.7 1.9,2"))
        put('m', parse(7.3f, "0.7,6.6 0.7,2|0.7,5.4 1.8,6.6 2.9,6.6 3.6,5.6 3.6,2|3.6,5.4 4.7,6.6 5.8,6.6 6.5,5.6 6.5,2"))
        put('n', parse(5.4f, "0.8,6.6 0.8,2|0.8,5.3 2.1,6.6 3.5,6.6 4.5,5.6 4.5,2"))
        put('o', parse(5.4f, "1.9,6.6 3.4,6.6 4.6,5.4 4.6,3.2 3.4,2 1.9,2 0.7,3.2 0.7,5.4 1.9,6.6"))
        put('p', parse(5.5f, "0.8,6.6 0.8,0|0.8,5.5 2,6.6 3.5,6.6 4.7,5.4 4.7,3.3 3.5,2 2,2 0.8,3.1"))
        put('q', parse(5.5f, "4.6,6.6 4.6,0|4.6,5.5 3.4,6.6 1.9,6.6 0.7,5.4 0.7,3.3 1.9,2 3.4,2 4.6,3.1"))
        put('r', parse(4.0f, "0.8,6.6 0.8,2|0.8,5 2,6.5 3.2,6.5 3.7,5.9"))
        put('s', parse(4.8f, "4.1,5.7 3.2,6.6 1.6,6.6 0.7,5.7 0.7,4.9 1.6,4.3 3.3,4 4.2,3.4 4.2,2.7 3.2,2 1.6,2 0.6,2.8"))
        put('t', parse(3.9f, "1.7,8.4 1.7,2.9 2.5,2 3.3,2.2|0.5,6.4 3.2,6.4"))
        put('u', parse(5.4f, "0.8,6.6 0.8,3.1 1.9,2 3.3,2 4.5,3.2|4.5,6.6 4.5,2"))
        put('v', parse(5.0f, "0.5,6.6 2.5,2 4.5,6.6"))
        put('w', parse(6.8f, "0.5,6.6 1.8,2 3.4,5.4 5,2 6.3,6.6"))
        put('x', parse(4.9f, "0.6,6.6 4.2,2|4.2,6.6 0.6,2"))
        put('y', parse(5.0f, "0.6,6.6 2.6,2.1|4.4,6.6 1.9,0.5 1.1,0 0.5,0.2"))
        put('z', parse(4.8f, "0.7,6.6 4.1,6.6 0.7,2 4.1,2"))

        // Digits 0-9
        put('0', parse(5.6f, "2,9 3.6,9 4.8,7.6 4.8,3.4 3.6,2 2,2 0.8,3.4 0.8,7.6 2,9|1.2,3.1 4.4,7.9"))
        put('1', parse(4.2f, "0.9,7.6 2.2,9 2.2,2|0.9,2 3.5,2"))
        put('2', parse(5.5f, "0.8,7.6 2,9 3.6,9 4.7,7.8 4.7,6.4 3.5,5.2 0.8,2 4.8,2"))
        put('3', parse(5.5f, "0.9,8.1 2,9 3.6,9 4.6,8 4.6,6.6 3.5,5.7 2.2,5.7|3.5,5.7 4.7,4.7 4.7,3.1 3.6,2 2,2 0.8,3"))
        put('4', parse(5.8f, "3.9,2 3.9,9 0.6,4.2 5,4.2"))
        put('5', parse(5.5f, "4.6,9 1.1,9 0.9,5.8 3.6,5.8 4.7,4.8 4.7,3.1 3.6,2 1.8,2 0.7,3"))
        put('6', parse(5.5f, "4.4,8.2 3.4,9 1.9,9 0.8,7.4 0.8,3.4 1.9,2 3.6,2 4.7,3.2 4.7,4.6 3.6,5.6 1.9,5.6 0.8,4.6"))
        put('7', parse(5.4f, "0.6,9 4.7,9 2,2"))
        put('8', parse(5.6f, "2,5.7 3.6,5.7 4.6,6.7 4.6,8 3.6,9 2,9 1,8 1,6.7 2,5.7|2,5.7 0.8,4.6 0.8,3.1 2,2 3.6,2 4.8,3.1 4.8,4.6 3.6,5.7"))
        put('9', parse(5.5f, "4.6,5.4 3.5,4.4 1.9,4.4 0.8,5.4 0.8,7.6 1.9,9 3.5,9 4.6,7.6 4.6,3.4 3.5,2 1.8,2 0.9,2.8"))

        // Punctuation & ASCII math
        put('.', parse(2.6f, "1.1,2.4 1.5,2.4 1.5,2 1.1,2 1.1,2.4"))
        put(',', parse(2.8f, "1.5,2.5 1.5,1.8 0.9,0.7"))
        put(':', parse(2.6f, "1.1,6.2 1.5,6.2 1.5,5.8 1.1,5.8 1.1,6.2|1.1,2.5 1.5,2.5 1.5,2.1 1.1,2.1 1.1,2.5"))
        put(';', parse(2.8f, "1.2,6.2 1.6,6.2 1.6,5.8 1.2,5.8 1.2,6.2|1.5,2.5 1.5,1.8 0.9,0.7"))
        put('!', parse(2.8f, "1.4,9 1.4,3.8|1.2,2.4 1.6,2.4 1.6,2 1.2,2 1.2,2.4"))
        put('?', parse(5.0f, "0.9,7.6 1.8,9 3.2,9 4.2,7.9 4.2,6.7 3.2,5.7 2.4,5.1 2.4,3.8|2.2,2.4 2.6,2.4 2.6,2 2.2,2 2.2,2.4"))
        put('-', parse(4.6f, "0.8,5.2 3.8,5.2"))
        put('−', parse(5.0f, "0.6,5.2 4.4,5.2"))
        put('+', parse(5.2f, "0.7,5.2 4.5,5.2|2.6,7.1 2.6,3.3"))
        put('=', parse(5.2f, "0.7,6.0 4.5,6.0|0.7,4.3 4.5,4.3"))
        put('_', parse(5.0f, "0.3,1.5 4.7,1.5"))
        put('/', parse(4.4f, "0.6,1.6 3.8,9.2"))
        put('\\', parse(4.4f, "0.6,9.2 3.8,1.6"))
        put('(', parse(3.3f, "2.5,9.3 1.4,7.6 1.1,5.3 1.4,3 2.5,1.3"))
        put(')', parse(3.3f, "0.8,9.3 1.9,7.6 2.2,5.3 1.9,3 0.8,1.3"))
        put('[', parse(3.4f, "2.6,9.3 1,9.3 1,1.3 2.6,1.3"))
        put(']', parse(3.4f, "0.8,9.3 2.4,9.3 2.4,1.3 0.8,1.3"))
        put('{', parse(3.8f, "2.8,9.3 1.9,8.7 1.9,6.2 1,5.3 1.9,4.4 1.9,1.9 2.8,1.3"))
        put('}', parse(3.8f, "1,9.3 1.9,8.7 1.9,6.2 2.8,5.3 1.9,4.4 1.9,1.9 1,1.3"))
        put('<', parse(4.8f, "4.1,7.3 0.8,5.2 4.1,3.1"))
        put('>', parse(4.8f, "0.8,7.3 4.1,5.2 0.8,3.1"))
        put('*', parse(4.8f, "2.4,7.6 2.4,3.8|0.8,6.7 4,4.7|4,6.7 0.8,4.7"))
        put('\'', parse(2.4f, "1.2,9.1 1.0,7.2"))
        put('"', parse(3.8f, "1.1,9.1 0.9,7.2|2.7,9.1 2.5,7.2"))
        put('`', parse(2.6f, "0.9,9.1 1.7,7.7"))
        put('~', parse(5.2f, "0.6,5.2 1.7,6.2 3.3,4.2 4.4,5.2"))
        put('^', parse(4.4f, "0.7,6.6 2.2,8.8 3.7,6.6"))
        put('&', parse(6.0f, "5.2,2 1.3,6.6 1.3,8.1 2.3,9 3.6,9 4.4,8.1 4.4,7 0.8,3.6 1.8,2 3.5,2 5.2,4.1"))
        put('|', parse(2.6f, "1.3,9.3 1.3,1.2"))
        put('#', parse(6.0f, "2,9 1.2,2|4.2,9 3.4,2|0.5,6.6 5.2,6.6|0.3,4.3 5,4.3"))
        put('%', parse(6.4f, "0.8,2.2 5.2,8.8|1.2,8.5 2,8.5 2.4,7.9 2,7.3 1.2,7.3 0.8,7.9 1.2,8.5|4.2,3.5 5,3.5 5.4,2.9 5,2.3 4.2,2.3 3.8,2.9 4.2,3.5"))
        put('@', parse(6.8f, "4.6,3.4 3.6,3.4 3,4.2 3,5.6 3.7,6.5 4.8,6.5 4.8,3.4 5.6,3.4 6,4.8 5.6,7.4 4.2,8.8 2,8.8 0.7,7.2 0.7,3.4 2,2 4.4,2"))
        put('$', parse(5.6f, "2.8,9.5 2.8,1.2|4.6,7.6 3.4,8.6 1.8,8.6 0.8,7.5 0.8,6.4 1.9,5.6 3.7,5.2 4.8,4.3 4.8,3.2 3.6,2.2 1.8,2.2 0.7,3.1"))

        // Greek & Circuit-Engineering Symbols
        put('α', parse(5.8f, "5,6.2 3.6,3 2.3,2 1.1,2.6 0.7,4.2 1.1,5.9 2.3,6.6 3.4,5.9 4.3,3.2 5,2"))
        put('β', parse(5.6f, "1,0 1,7.5 2.2,9 3.6,9 4.5,7.9 4.5,6.6 3.2,5.7 1.8,5.7|3.2,5.7 4.8,4.6 4.8,3 3.5,2 1.9,2 1,2.8"))
        put('γ', parse(5.2f, "0.6,6.6 2.5,3.2 2.5,0|4.6,6.6 2.5,3.2"))
        put('δ', parse(5.4f, "4.4,8.2 3.2,9 1.9,8.8 1.5,7.7 3.8,5.6 4.6,4.3 4.6,3 3.4,2 1.9,2 0.9,3.1 0.9,4.6 2,5.6 3.8,5.6"))
        put('ε', parse(4.8f, "4.1,6.1 3.1,6.7 1.8,6.7 1,5.8 1,4.9 1.9,4.4 3.2,4.4|1.9,4.4 0.9,3.8 0.9,2.7 1.9,2 3.2,2 4.2,2.7"))
        put('θ', parse(5.6f, "2.2,9 3.4,9 4.6,7.4 4.6,3.6 3.4,2 2.2,2 1,3.6 1,7.4 2.2,9|1,5.5 4.6,5.5"))
        put('λ', parse(5.4f, "1.1,9 2.1,9 4.7,2|2.9,6.2 0.7,2"))
        put('μ', parse(5.8f, "1,0 1,6.6|1,3.4 2.1,2.1 3.4,2.1 4.5,3.5|4.5,6.6 4.5,2"))
        put('π', parse(6.0f, "0.6,6.3 5.4,6.3|1.8,6.3 1.5,2|4.1,6.3 4.1,2.7 4.7,2 5.3,2.3"))
        put('σ', parse(5.8f, "5.2,6.6 2.1,6.6 0.9,5.4 0.9,3.2 2,2 3.5,2 4.6,3.3 4.6,5.2 3.4,6.6"))
        put('τ', parse(5.2f, "0.6,6.3 4.8,6.3|2.6,6.3 2.6,2.8 3.3,2 4.2,2.2"))
        put('φ', parse(6.0f, "3,9.2 3,0|1.9,6.5 4.1,6.5 5.1,5.3 5.1,3.4 4.1,2.2 1.9,2.2 0.9,3.4 0.9,5.3 1.9,6.5"))
        put('ω', parse(6.8f, "1.2,6.6 0.7,4.9 0.7,3 1.6,2 2.6,2.2 3.4,3.4 3.4,5|3.4,3.4 4.2,2.2 5.2,2 6.1,3 6.1,4.9 5.5,6.6"))
        put('Ω', parse(6.8f, "0.7,2 2.4,2 1.2,3.8 1,6.2 2.1,8.2 3.4,9 4.7,8.2 5.8,6.2 5.6,3.8 4.4,2 6.1,2"))
        put('Δ', parse(6.4f, "0.6,2 3.2,9 5.8,2 0.6,2"))
        put('Σ', parse(6.0f, "5.2,9 0.8,9 3.6,5.5 0.8,2 5.2,2"))
        put('Φ', parse(6.4f, "3.2,9.3 3.2,1.7|2.2,7.6 4.2,7.6 5.4,6.3 5.4,4.7 4.2,3.4 2.2,3.4 1,4.7 1,6.3 2.2,7.6"))
        put('Ψ', parse(6.6f, "3.3,9 3.3,2|1,8.2 1,5.5 2.1,4.2 4.5,4.2 5.6,5.5 5.6,8.2"))
        put('∫', parse(4.0f, "3.3,9.4 2.5,9.6 2,8.8 1.9,2.2 1.4,1.2 0.6,1.4"))
        put('∑', parse(6.0f, "5.2,9 0.8,9 3.6,5.5 0.8,2 5.2,2"))
        put('√', parse(5.6f, "0.5,4.8 1.5,4.8 2.5,1.8 4.5,9.2 5.3,9.2"))
        put('∞', parse(7.6f, "3.8,5.2 2.6,6.6 1.4,6.6 0.6,5.2 1.4,3.8 2.6,3.8 3.8,5.2 5,6.6 6.2,6.6 7,5.2 6.2,3.8 5,3.8 3.8,5.2"))
        put('≈', parse(5.6f, "0.6,6.1 1.7,6.9 3.5,5.4 4.8,6.2|0.6,4.1 1.7,4.9 3.5,3.4 4.8,4.2"))
        put('≠', parse(5.4f, "0.7,6.0 4.6,6.0|0.7,4.3 4.6,4.3|1.5,2.4 3.9,8.0"))
        put('≤', parse(5.2f, "4.4,7.8 0.9,5.8 4.4,3.8|0.9,2.6 4.4,2.6"))
        put('≥', parse(5.2f, "0.9,7.8 4.4,5.8 0.9,3.8|0.9,2.6 4.4,2.6"))
        put('±', parse(5.4f, "0.8,6.0 4.6,6.0|2.7,7.9 2.7,4.1|0.8,2.6 4.6,2.6"))
        put('×', parse(5.2f, "0.9,6.9 4.3,3.5|4.3,6.9 0.9,3.5"))
        put('·', parse(3.0f, "1.3,5.4 1.7,5.4 1.7,5.0 1.3,5.0 1.3,5.4"))
        put('•', parse(3.2f, "1.2,5.6 2.0,5.6 2.0,4.8 1.2,4.8 1.2,5.6"))
        put('÷', parse(5.4f, "0.8,5.2 4.6,5.2|2.5,7.3 2.9,7.3 2.9,6.9 2.5,6.9 2.5,7.3|2.5,3.5 2.9,3.5 2.9,3.1 2.5,3.1 2.5,3.5"))
        put('→', parse(6.4f, "0.6,5.2 5.6,5.2|4.1,6.7 5.6,5.2 4.1,3.7"))
        put('∠', parse(5.6f, "4.8,2.4 0.8,2.4 4.4,8.0"))
        put('∥', parse(4.4f, "1.4,8.8 1.4,2.0|3.0,8.8 3.0,2.0"))
        put('°', parse(3.6f, "1.3,9.0 2.3,9.0 2.8,8.3 2.3,7.6 1.3,7.6 0.8,8.3 1.3,9.0"))
    }

    private val fallbackGlyph: GlyphDef = glyphs['?'] ?: GlyphDef(4.0f, emptyList())

    fun glyphAdvance(ch: Char, capHeightMm: Float): Float {
        val g = glyphs[ch] ?: fallbackGlyph
        return (g.advance / CAP_HEIGHT) * capHeightMm
    }

    fun measureWidth(text: String, capHeightMm: Float, letterSpacingFactor: Float = 1.0f): Float {
        var total = 0f
        for (ch in text) {
            total += glyphAdvance(ch, capHeightMm) * letterSpacingFactor
        }
        return total
    }

    /**
     * Renders a single character at baseline origin (originX, originY) rotated by angleRad.
     * Supports optional italic slant, cursive wobble, and simulated double-pass bold.
     */
    fun renderChar(
        ch: Char,
        originX: Float,
        originY: Float,
        capHeightMm: Float,
        angleRad: Float = 0f,
        italicSlant: Float = 0f,
        cursiveWobble: Boolean = false,
        charIndex: Int = 0,
        doublePassBold: Boolean = false
    ): List<Polyline> {
        val g = glyphs[ch] ?: fallbackGlyph
        if (g.strokes.isEmpty()) return emptyList()

        val scale = capHeightMm / CAP_HEIGHT
        val cosA = cos(angleRad.toDouble()).toFloat()
        val sinA = sin(angleRad.toDouble()).toFloat()
        val wobbleY = if (cursiveWobble) sin(charIndex * 1.73).toFloat() * (capHeightMm * 0.045f) else 0f
        val extraSlant = if (cursiveWobble) cos(charIndex * 1.27).toFloat() * 0.06f else 0f
        val totalSlant = italicSlant + extraSlant

        val out = ArrayList<Polyline>(if (doublePassBold) g.strokes.size * 2 else g.strokes.size)

        fun emitPass(dxOff: Float, dyOff: Float) {
            for (stroke in g.strokes) {
                val pts = stroke.map { (gx, gy) ->
                    val ly = (gy - BASELINE) * scale + wobbleY + dyOff
                    val lx = gx * scale + totalSlant * ly + dxOff
                    Point2D(
                        xMm = originX + lx * cosA - ly * sinA,
                        yMm = originY + lx * sinA + ly * cosA
                    )
                }
                if (pts.size >= 2) out.add(Polyline(pts))
            }
        }

        emitPass(0f, 0f)
        if (doublePassBold) {
            // Subtle offset suited for 0.7 mm gel pen so bold reads crisp without blotting
            val off = (capHeightMm * 0.045f).coerceIn(0.12f, 0.28f)
            emitPass(off, 0f)
        }
        return out
    }

    /** Renders a full single-line string starting at (startX, baselineY) and returns polylines + endX. */
    fun renderString(
        text: String,
        startX: Float,
        baselineY: Float,
        capHeightMm: Float,
        angleRad: Float = 0f,
        italicSlant: Float = 0f,
        cursiveWobble: Boolean = false,
        doublePassBold: Boolean = false,
        letterSpacingFactor: Float = 1.0f,
        startIndex: Int = 0
    ): Pair<List<Polyline>, Float> {
        val out = ArrayList<Polyline>()
        val cosA = cos(angleRad.toDouble()).toFloat()
        val sinA = sin(angleRad.toDouble()).toFloat()
        var dist = 0f
        for (i in text.indices) {
            val ch = text[i]
            val ox = startX + dist * cosA
            val oy = baselineY + dist * sinA
            out.addAll(
                renderChar(
                    ch = ch,
                    originX = ox,
                    originY = oy,
                    capHeightMm = capHeightMm,
                    angleRad = angleRad,
                    italicSlant = italicSlant,
                    cursiveWobble = cursiveWobble,
                    charIndex = startIndex + i,
                    doublePassBold = doublePassBold
                )
            )
            dist += glyphAdvance(ch, capHeightMm) * letterSpacingFactor
        }
        return out to dist
    }
}
