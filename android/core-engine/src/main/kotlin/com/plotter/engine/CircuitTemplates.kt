package com.plotter.engine

/**
 * 3 built-in circuit-engineering starter templates exercising Markdown, pipe tables,
 * LaTeX math (inline & display), and inline <svg> schematics.
 */
object CircuitTemplates {
    data class Template(
        val id: String,
        val title: String,
        val shortLabel: String,
        val content: String
    )

    private const val D = "$"
    private const val DD = "$$"

    val rcLowPass = Template(
        id = "rc_low_pass",
        title = "RC Low-Pass Filter",
        shortLabel = "RC Filter",
        content = """
# RC Low-Pass Filter

First-order **passive** filter attenuating frequencies above ${D}f_c${D}.

<svg viewBox="0 0 180 68">
  <text x="4" y="21" size="5">Vin</text>
  <line x1="18" y1="20" x2="36" y2="20"/>
  <path d="M 36 20 L 42 13 L 50 27 L 58 13 L 66 27 L 74 13 L 80 20"/>
  <text x="53" y="10" size="5">R</text>
  <line x1="80" y1="20" x2="152" y2="20"/>
  <circle cx="116" cy="20" r="2"/>
  <text x="155" y="22" size="5">Vout</text>
  <line x1="116" y1="20" x2="116" y2="34"/>
  <line x1="103" y1="34" x2="129" y2="34"/>
  <line x1="103" y1="41" x2="129" y2="41"/>
  <text x="133" y="40" size="5">C</text>
  <line x1="116" y1="41" x2="116" y2="54"/>
  <line x1="104" y1="54" x2="128" y2="54"/>
  <line x1="108" y1="59" x2="124" y2="59"/>
  <line x1="112" y1="64" x2="120" y2="64"/>
</svg>

## Transfer Function

${DD}H(j\omega) = \frac{1}{1 + j\omega R C}${DD}

Cutoff frequency with ${D}R = 10k\Omega${D}, ${D}C = 100nF${D}:

${DD}f_c = \frac{1}{2\pi R C} \approx 159.2 Hz${DD}

| Param | Value | Note |
|---|---|---|
| R | 10 k\Omega | 1% film |
| C | 100 nF | C0G |
| fc | 159 Hz | -3 dB |
""".trimIndent()
    )

    val invertingOpAmp = Template(
        id = "inverting_opamp",
        title = "Inverting Op-Amp",
        shortLabel = "Op-Amp",
        content = """
# Inverting Op-Amp

Closed-loop **inverting** amplifier with virtual ground at the minus input.

<svg viewBox="0 0 185 80">
  <text x="3" y="42" size="5">Vin</text>
  <line x1="18" y1="40" x2="30" y2="40"/>
  <path d="M 30 40 L 35 34 L 41 46 L 47 34 L 53 46 L 58 40"/>
  <text x="36" y="31" size="5">Rin</text>
  <line x1="58" y1="40" x2="88" y2="40"/>
  <circle cx="72" cy="40" r="2"/>
  <line x1="72" y1="40" x2="72" y2="14"/>
  <line x1="72" y1="14" x2="94" y2="14"/>
  <path d="M 94 14 L 99 8 L 105 20 L 111 8 L 117 20 L 122 14"/>
  <text x="102" y="6" size="5">Rf</text>
  <line x1="122" y1="14" x2="146" y2="14"/>
  <line x1="146" y1="14" x2="146" y2="48"/>
  <polygon points="88,28 88,68 134,48"/>
  <text x="93" y="43" size="6">-</text>
  <text x="93" y="59" size="6">+</text>
  <line x1="88" y1="56" x2="72" y2="56"/>
  <line x1="72" y1="56" x2="72" y2="66"/>
  <line x1="62" y1="66" x2="82" y2="66"/>
  <line x1="66" y1="71" x2="78" y2="71"/>
  <line x1="134" y1="48" x2="156" y2="48"/>
  <circle cx="146" cy="48" r="2"/>
  <text x="159" y="50" size="5">Vout</text>
</svg>

## Gain Equation

${DD}A_v = -\frac{R_f}{R_{in}} = -10${DD}

| Spec | Value | Unit |
|---|---|---|
| Rin | 10 | k\Omega |
| Rf | 100 | k\Omega |
| Gain | -10 | V/V |
| Phase | 180 | ° |
""".trimIndent()
    )

    val kvlRlc = Template(
        id = "kvl_rlc",
        title = "KVL / RLC Impedance",
        shortLabel = "KVL / RLC",
        content = """
# KVL & Series RLC

Kirchhoff voltage law around a **single** closed loop:

${DD}\sum V_k = 0${DD}

Complex impedance across resistor, inductor, and capacitor:

${DD}Z = R + j(\omega L - \frac{1}{\omega C})${DD}

## Resonance Condition

At ${D}\omega_0${D}, inductive and capacitive reactances cancel (${D}X_L = X_C${D}):

${DD}\omega_0 = \frac{1}{\sqrt{L C}}${DD}

| Element | Reactance | Phase |
|---|---|---|
| R | R | 0° |
| L | +\omega L | +90° |
| C | -1/(\omega C) | -90° |

> Minimum ${D}|Z| = R${D} at resonance ${D}\omega_0${D}.
""".trimIndent()
    )

    val all: List<Template> = listOf(rcLowPass, invertingOpAmp, kvlRlc)

    // Quick-insert SVG schematic snippet strings for DocEditorPanel
    const val SVG_RESISTOR = """<svg viewBox="0 0 120 26"><line x1="6" y1="14" x2="30" y2="14"/><path d="M 30 14 L 36 7 L 44 21 L 52 7 L 60 21 L 68 7 L 74 14"/><line x1="74" y1="14" x2="112" y2="14"/><text x="48" y="6" size="5">R</text></svg>"""
    const val SVG_CAPACITOR = """<svg viewBox="0 0 100 32"><line x1="10" y1="16" x2="44" y2="16"/><line x1="44" y1="6" x2="44" y2="26"/><line x1="56" y1="6" x2="56" y2="26"/><line x1="56" y1="16" x2="90" y2="16"/><text x="47" y="5" size="5">C</text></svg>"""
    const val SVG_INDUCTOR = """<svg viewBox="0 0 120 28"><line x1="6" y1="16" x2="26" y2="16"/><path d="M 26 16 Q 34 2 42 16 Q 50 2 58 16 Q 66 2 74 16 Q 82 2 90 16"/><line x1="90" y1="16" x2="114" y2="16"/><text x="55" y="6" size="5">L</text></svg>"""
    const val SVG_OPAMP = """<svg viewBox="0 0 120 56"><polygon points="34,8 34,48 84,28"/><line x1="10" y1="20" x2="34" y2="20"/><line x1="10" y1="36" x2="34" y2="36"/><line x1="84" y1="28" x2="110" y2="28"/><text x="39" y="22" size="5">-</text><text x="39" y="38" size="5">+</text></svg>"""
    const val SVG_GND = """<svg viewBox="0 0 60 36"><line x1="30" y1="4" x2="30" y2="18"/><line x1="14" y1="18" x2="46" y2="18"/><line x1="20" y1="24" x2="40" y2="24"/><line x1="26" y1="30" x2="34" y2="30"/></svg>"""
    const val SVG_DIODE = """<svg viewBox="0 0 100 32"><line x1="10" y1="16" x2="40" y2="16"/><polygon points="40,7 40,25 58,16"/><line x1="58" y1="7" x2="58" y2="25"/><line x1="58" y1="16" x2="90" y2="16"/><text x="45" y="5" size="5">D</text></svg>"""
    const val SVG_LED = """<svg viewBox="0 0 100 38"><line x1="10" y1="22" x2="40" y2="22"/><polygon points="40,13 40,31 58,22"/><line x1="58" y1="13" x2="58" y2="31"/><line x1="58" y1="22" x2="90" y2="22"/><line x1="49" y1="11" x2="58" y2="3"/><line x1="56" y1="12" x2="65" y2="4"/><text x="10" y="9" size="5">LED</text></svg>"""
    const val SVG_ZENER = """<svg viewBox="0 0 100 32"><line x1="10" y1="16" x2="40" y2="16"/><polygon points="40,7 40,25 58,16"/><path d="M 54 7 L 58 7 L 58 25 L 62 25"/><line x1="58" y1="16" x2="90" y2="16"/><text x="45" y="5" size="5">ZD</text></svg>"""
    const val SVG_BJT = """<svg viewBox="0 0 90 60"><line x1="10" y1="30" x2="36" y2="30"/><line x1="36" y1="16" x2="36" y2="44"/><line x1="36" y1="24" x2="60" y2="12"/><line x1="60" y1="12" x2="60" y2="4"/><line x1="36" y1="36" x2="60" y2="48"/><line x1="60" y1="48" x2="60" y2="56"/><text x="64" y="14" size="5">C</text><text x="64" y="50" size="5">E</text><text x="12" y="26" size="5">B</text></svg>"""
    const val SVG_MOSFET = """<svg viewBox="0 0 90 60"><line x1="10" y1="30" x2="32" y2="30"/><line x1="32" y1="16" x2="32" y2="44"/><line x1="38" y1="14" x2="38" y2="46"/><line x1="38" y1="18" x2="60" y2="18"/><line x1="60" y1="18" x2="60" y2="4"/><line x1="38" y1="42" x2="60" y2="42"/><line x1="60" y1="42" x2="60" y2="56"/><text x="64" y="16" size="5">D</text><text x="64" y="48" size="5">S</text><text x="12" y="26" size="5">G</text></svg>"""
    const val SVG_DC_SOURCE = """<svg viewBox="0 0 70 60"><line x1="35" y1="4" x2="35" y2="16"/><circle cx="35" cy="30" r="14"/><text x="32" y="26" size="5">+</text><text x="32" y="38" size="5">-</text><line x1="35" y1="44" x2="35" y2="56"/></svg>"""
    const val SVG_AC_SOURCE = """<svg viewBox="0 0 70 60"><line x1="35" y1="4" x2="35" y2="16"/><circle cx="35" cy="30" r="14"/><path d="M 27 30 Q 31 21 35 30 Q 39 39 43 30"/><line x1="35" y1="44" x2="35" y2="56"/></svg>"""
    const val SVG_SWITCH = """<svg viewBox="0 0 100 30"><line x1="10" y1="20" x2="36" y2="20"/><circle cx="36" cy="20" r="2"/><line x1="36" y1="20" x2="62" y2="9"/><circle cx="64" cy="20" r="2"/><line x1="64" y1="20" x2="90" y2="20"/><text x="44" y="7" size="5">SW</text></svg>"""
    const val SVG_POTENTIOMETER = """<svg viewBox="0 0 120 40"><line x1="6" y1="24" x2="30" y2="24"/><path d="M 30 24 L 36 17 L 44 31 L 52 17 L 60 31 L 68 17 L 74 24"/><line x1="74" y1="24" x2="112" y2="24"/><line x1="52" y1="4" x2="52" y2="16"/><line x1="48" y1="12" x2="52" y2="16"/><line x1="56" y1="12" x2="52" y2="16"/><text x="58" y="10" size="5">POT</text></svg>"""
}