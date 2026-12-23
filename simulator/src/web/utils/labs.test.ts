import { describe, expect, it } from 'vitest';
import { decodePlt } from '../../protocol/pltCodec.ts';
import { defaultCircuitParams, polylinesToPlt, simulateDecouplingDroop, solveCircuitPlot, decodeAdcKey } from './circuitEngine.ts';
import { buildSampleLuminanceGrid, decodeGaps, encodeGaps, evaluateEightEngines, IrIndexEngine, levenshteinDistance, RANKER_PRESETS } from './irLabEngine.ts';

describe('IR Lab and Circuits Lab engines', () => {
  it('evaluates IR preprocessing, Boolean merge, TF-IDF, Levenshtein, and 8 image plugins', () => {
    expect(decodeGaps(encodeGaps([0, 3, 7]))).toEqual([0, 3, 7]);
    const idx = new IrIndexEngine([
      { id: 'd1', title: 'RC Low-Pass', body: 'Resistor and capacitor filter', tags: ['rc'] },
      { id: 'd2', title: 'RLC Step', body: 'Inductor and capacitor', tags: ['rlc'] },
    ]);
    const boolRes = idx.search('resistor AND capacitor');
    expect(boolRes.hits.map((h) => h.id)).toEqual(['d1']);
    const typo = idx.search('resister');
    expect(typo.hits.length).toBe(0);
    expect(typo.suggestion).toBe('resistor');
    const notRes = idx.search('capacitor not inductor');
    expect(notRes.hits.map((h) => h.id)).toEqual(['d1']);
    const multiTypo = idx.search('resister filter');
    expect(multiTypo.suggestion).toBe('resistor filter');
    const freqIdx = new IrIndexEngine([{ id: 'f1', title: 'Filters', body: 'High frequencies attenuation', tags: [] }]);
    expect(freqIdx.search('frequensies').suggestion).toBe('frequencies');
    expect(levenshteinDistance('kitten', 'sitting')).toBe(3);

    const grid = buildSampleLuminanceGrid('portrait', 32);
    const ranked = evaluateEightEngines(grid, 32, RANKER_PRESETS.BALANCED.weights);
    expect(ranked.length).toBe(8);
    expect(ranked[0].score >= ranked[7].score).toBe(true);
  });

  it('solves all 6 circuit topologies, generates valid v2 .plt, and simulates cap droop + ADC ladder', () => {
    const base = defaultCircuitParams();
    for (const topology of ['RC_LOW_PASS', 'RC_HIGH_PASS', 'SERIES_RLC', 'INVERTING_OPAMP', 'NON_INVERTING_OPAMP', 'THEVENIN_MAX_POWER'] as const) {
      for (const plotKind of ['BODE', 'STEP', 'PHASOR'] as const) {
        const res = solveCircuitPlot({ ...base, topology, plotKind, rOhm: 10000 });
        expect(res.polylines.length).toBeGreaterThan(1);
      }
    }
    const thStep = solveCircuitPlot({ ...base, topology: 'THEVENIN_MAX_POWER', plotKind: 'STEP' });
    const thCurve = thStep.polylines[1];
    const peakIdx = thCurve.reduce((best, pt, i, arr) => (pt[1] > arr[best][1] ? i : best), 0);
    expect(Math.abs(peakIdx - Math.floor((thCurve.length - 1) / 2))).toBeLessThanOrEqual(1);
    const opSlow = solveCircuitPlot({ ...base, topology: 'INVERTING_OPAMP', plotKind: 'STEP', gbwHz: 200_000 });
    const opFast = solveCircuitPlot({ ...base, topology: 'INVERTING_OPAMP', plotKind: 'STEP', gbwHz: 5_000_000 });
    expect(opSlow.xLabel).not.toBe(opFast.xLabel);
    const plt = polylinesToPlt(solveCircuitPlot(base).polylines);
    const dec = decodePlt(plt);
    expect(dec.ok && dec.file.header.protocolVersion === 2 && dec.file.frames.length > 5).toBe(true);

    expect(simulateDecouplingDroop(0, 1500).brownout).toBe(true);
    expect(simulateDecouplingDroop(1000, 1500).brownout).toBe(false);
    expect(decodeAdcKey(175)).toBe('1');
    expect(decodeAdcKey(2950)).toBe('#');
  });
});