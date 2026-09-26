/*
 * 
 * This is jemula.
 *
 *    Copyright (c) 2006-2009 Stefan Mangold, Fabian Dreier, Stefan Schmid
 *    All rights reserved. Urheberrechtlich geschuetzt.
 *    
 *    Redistribution and use in source and binary forms, with or without modification,
 *    are permitted provided that the following conditions are met:
 *    
 *      Redistributions of source code must retain the above copyright notice,
 *      this list of conditions and the following disclaimer. 
 *    
 *      Redistributions in binary form must reproduce the above copyright notice,
 *      this list of conditions and the following disclaimer in the documentation and/or
 *      other materials provided with the distribution. 
 *    
 *      Neither the name of any affiliation of Stefan Mangold nor the names of its contributors
 *      may be used to endorse or promote products derived from this software without
 *      specific prior written permission. 
 *    
 *    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY
 *    EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES
 *    OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 *    IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 *    INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING,
 *    BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA,
 *    OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 *    WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 *    ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY
 *    OF SUCH DAMAGE.
 *    
 */

package statistics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * @author Stefan Mangold
 * 
 */
public class JEStatEvalDelay extends JEStatEval {

	private final int theHistogramNumOfBins;
	private final double theHistogramMax_ms;
	private List<Integer> theBins;


	public JEStatEvalDelay(String aPath, String aFileName) {
		this(aPath, aFileName, getDefaultHeaderLine());
	}

	public JEStatEvalDelay(String aPath, String aFileName, int aNumOfBins, double aHistogramMax_ms) {
		this(aPath, aFileName, getDefaultHeaderLine(), aNumOfBins, aHistogramMax_ms);
	}

	public JEStatEvalDelay(String aPath, String aFileName, String[] aHeaderLine) {
		super(aPath, aFileName, aHeaderLine);
		this.output = new ArrayList<>(9); // Each output line contains 9 strings
		this.theHistogramNumOfBins = 50; // arbitrary default value
		this.theHistogramMax_ms = 100.0; // arbitrary default value
		this.reset_histogram();
	}

	public JEStatEvalDelay(String aPath, String aFileName, String[] aHeaderLine, int aNumOfBins, double aHistogramMax_ms) {
		super(aPath, aFileName, aHeaderLine);
		this.output = new ArrayList<>(9); // Each output line contains 9 strings
		this.theHistogramNumOfBins = aNumOfBins;
		this.theHistogramMax_ms = aHistogramMax_ms;
		this.reset_histogram();
	}

	private static String[] getDefaultHeaderLine() {
		return new String[] {"time[ms]","#packets last interval ","#packets overall","avrg last interval [ms]","max last interval [ms]","avrg overall [ms]","max overall [ms]","BinWidth[ms]","Histogram"};
	}

	@Override
	public void reset() {
		super.reset();
		reset_histogram();
	}

	private void reset_histogram() {
		// Bins are 1-based: writeOutput() prints 1..theHistogramNumOfBins, so
		// the list needs one extra slot at the front that is never printed.
		//
		// This used to pad with n nulls and then INSERT n zeros at positions
		// 1..n, which grew the list to 2n: index 0 null, 1..n zero, and n-1
		// trailing nulls. Index 0 being null meant any sample landing there
		// died on an unboxing NPE rather than being counted.
		this.theBins = new ArrayList<>();
		for (int cnt = 0; cnt <= this.theHistogramNumOfBins; cnt++) {
			this.theBins.add(0);
		}
	}

	public void evaluation(double anEvalTime_ms) {

		int aNumOfSamples = this.theSampleList1.size();
		this.theSum1 = this.theSum1 + aNumOfSamples;

		double anAverage1 = 0.0;
		int cnt = 0;
		for (cnt = 0; cnt < aNumOfSamples; cnt++) {
			if (this.theSampleList1.get(cnt) != null) {
				anAverage1 = anAverage1 + (Integer) this.theSampleList1.get(cnt);
			}
		}
		anAverage1 = (cnt > 0) ? anAverage1 / cnt : 0.0;

		double anAverage2 = 0.0;
		for (cnt = 0; cnt < aNumOfSamples; cnt++) {
			if (this.theSampleList2.get(cnt) != null) {
				anAverage2 = anAverage2 + (Long) this.theSampleList2.get(cnt);
			}
		}
		anAverage2 = (cnt > 0) ? anAverage2 / cnt : 0.0;

		for (cnt = 0; cnt < aNumOfSamples; cnt++) {
			if (this.theSampleList2.get(cnt) != null) {
				this.theSum2 = this.theSum2 + (Long) this.theSampleList2.get(cnt);
			}
		}

		double anAverage3 = 0.0;
		double aMax3 = 0.0;
		for (cnt = 0; cnt < this.theSampleList3.size(); cnt++) {
			if (this.theSampleList3.get(cnt) != null) {
				anAverage3 = anAverage3 + (Double) this.theSampleList3.get(cnt);
				if ((Double) this.theSampleList3.get(cnt) > aMax3) {
					aMax3 = (Double) this.theSampleList3.get(cnt);
				}
			}
		}
		// An interval with no packets has no average delay. It used to be
		// computed as 0.0/0 = NaN, and because the overall columns below
		// multiply each interval's average by its sample count, 0 * NaN = NaN
		// poisoned every subsequent row for the rest of the run.
		anAverage3 = (cnt > 0) ? anAverage3 / cnt : 0.0;

		for (cnt = 0; cnt < this.theSampleList3.size(); cnt++) {
			if (this.theSampleList3.get(cnt) != null) {
				this.theSum3 = this.theSum3 + (Double) this.theSampleList3.get(cnt);
			}
		}

		this.theEvalList1.add(anEvalTime_ms);

//		if (this.theSampleList1.size() > 0) {
//			this.theEvalList2.add(this.theSampleList1.get(this.theSampleList1.size() - 1));
//		} else {
//			this.theEvalList2.add(Double.NaN);
//		}
//
		this.theEvalList3.add(aNumOfSamples);
		this.theEvalList4.add(this.theSum1);
		this.theEvalList5.add(anAverage3);
		this.theEvalList6.add(aMax3);

		// The overall average is the packet-weighted mean of the per-interval
		// averages, i.e. the mean delay over every packet seen so far.
		//
		// The loop starts at 0. It used to start at 1, skipping interval 0's
		// contribution to the numerator while still dividing by theSum1,
		// which counts ALL intervals including 0 - so every "avrg overall"
		// was biased low and the very first row was always exactly 0.0.
		double aSumOfWeightedAverage_ms = 0.0;
		double anOverallMax_ms = 0.0;
		for (cnt = 0; cnt < this.theEvalList3.size(); cnt++) {
			if (this.theEvalList3.get(cnt) != null) {
				double aWeight = this.theEvalList3.get(cnt).doubleValue();
				aSumOfWeightedAverage_ms = aSumOfWeightedAverage_ms + aWeight * (Double) this.theEvalList5.get(cnt);
				// The overall maximum is the largest per-interval maximum -
				// an actual maximum. It used to be computed the same way as
				// the average, as a packet-weighted MEAN of the per-interval
				// maxima, which is structurally always <= the true maximum
				// and was published under the heading "max".
				anOverallMax_ms = Math.max(anOverallMax_ms, (Double) this.theEvalList6.get(cnt));
			}
		}
		// No packets yet means no average to report; dividing by theSum1 == 0
		// would emit NaN in the first rows of every run.
		double anOverallAverage_ms = (this.theSum1 > 0) ? aSumOfWeightedAverage_ms / this.theSum1 : 0.0;
		this.theEvalList7.add(anOverallAverage_ms);
		this.theEvalList8.add(anOverallMax_ms);

		writeOutput();
		// The same row, drawn on the timeline page's Delay plot.
		plot.JEStatPlots.row(this.toString(), anEvalTime_ms, anAverage3, aNumOfSamples);

		this.theSampleList1.clear();
		this.theSampleList2.clear();
		this.theSampleList3.clear();
		super.sampleMap = new HashMap<>();
	}

	private void writeOutput() {
		//Clear old output
		this.output.clear();

		this.output.add(lastElement(this.theEvalList1).toString()); 		// time[ms]
		this.output.add(lastElement(this.theEvalList3).toString()); 		// #packets
		this.output.add(lastElement(this.theEvalList4).toString()); 		// overall packet #
		this.output.add(lastElement(this.theEvalList5).toString()); 		// avrg[ms]
		this.output.add(lastElement(this.theEvalList6).toString()); 		// max[ms]
		this.output.add(lastElement(this.theEvalList7).toString()); 		// overall avrg[ms]
		this.output.add(lastElement(this.theEvalList8).toString()); 		// overall max[ms]
		this.output.add(Double.toString(this.theHistogramMax_ms / this.theHistogramNumOfBins));	// BinWidth[ms]

		StringBuilder strBu = new StringBuilder();
		for (int hist_cnt = 1; hist_cnt <= this.theHistogramNumOfBins; hist_cnt++) {
			strBu.append(this.theBins.get(hist_cnt)).append(" ");
		}
        this.output.add(strBu.toString());

		super.write();
	}
	
	@Override
	public void sample(double aTime_ms, int aValue1, long aValue2, double aValue3) {
        super.sample(aTime_ms, aValue1, aValue2, aValue3);
        // now increment the bin value of the histogram. For this, calculate the right bin.
        int aBin = (int)Math.round(0.5 + aValue3/this.theHistogramMax_ms * this.theHistogramNumOfBins);
        // Clamp at both ends. The upper clamp has always folded overflow into
        // the last bin; the lower one was missing, so a delay below the
        // histogram's range produced bin 0 or negative - an NPE or an
        // IndexOutOfBoundsException in the middle of a run. Folding underflow
        // into the first bin is symmetric with the existing overflow
        // behaviour and keeps every sample represented in the printed
        // histogram rather than silently dropping it.
        aBin = Math.min(aBin, this.theHistogramNumOfBins);
        aBin = Math.max(aBin, 1);
        this.theBins.set(aBin,(this.theBins.get(aBin)) + 1);

	}

	@Override
	public boolean sampleNoDuplicate(double aTimeMs, int aValue1, long aValue2,	double aValue3) {
		boolean toSample = (sampleMap.get(aValue2) == null);
		if(toSample) {
		   sample(aTimeMs, aValue1, aValue2, aValue3);
		}
		return toSample;
	}
}
