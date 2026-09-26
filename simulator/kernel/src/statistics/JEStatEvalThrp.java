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

/**
 * @author Stefan Mangold
 *
 */
public class JEStatEvalThrp extends JEStatEval {

	/**
	 *
	 */
	/**
	 * Simulated time at which sampling began, in ms.
	 *
	 * <p>Overall throughput is bytes-so-far over time-so-far, and samples are
	 * only collected once the scenario's {@code EvaluationStarttime_ms} has
	 * passed - so the elapsed time in the denominator has to be measured from
	 * that instant, not from the start of the run. Defaults to 0, which is
	 * what every scenario in this repository but one uses.
	 */
	private double evaluationStartTime_ms = 0.0;

	/** @see #evaluationStartTime_ms */
	public void setEvaluationStartTime_ms(double aStartTime_ms) {
		this.evaluationStartTime_ms = aStartTime_ms;
	}

	public JEStatEvalThrp(String aPath, String aFileName) {
		this(aPath, aFileName, getDefaultHeaderLine(aFileName.toLowerCase()));
	}
	public JEStatEvalThrp(String aPath, String aFileName, String[] aHeaderLine) {
		super(aPath, aFileName, aHeaderLine);
		this.output = new ArrayList<>(7); // Each output line contains 7 strings
		this.message(this.getClass().getSimpleName() + " constructor done.", 0);
	}

	private static String[] getDefaultHeaderLine(String aFileName) {
		if(aFileName.contains("offer")) {
			return new String[]{"time[ms]", "#packets last interval", "#packets overall", "overall avrg. packetsize [byte]", "overall sum packetsize [byte]", "overall offer [Mb/s]", "offer last interval [Mb/s]"};
		} else {
			return new String[]{"time[ms]", "#packets last interval", "#packets overall", "overall avrg. packetsize [byte]", "overall sum packetsize [byte]", "overall thrp [Mb/s]", "thrp last interval [Mb/s]"};
		}
	}

	public void evaluation(double anEvalTime_ms) {

		int aNumberOfSamples = this.theSampleList1.size();

		this.theSum1 = this.theSum1 + aNumberOfSamples;


		double anAverage1 = 0.0;
		int cnt = 0;
		for (cnt = 0; cnt < aNumberOfSamples; cnt++) {
			if (this.theSampleList1.get(cnt) != null) {
				anAverage1 = anAverage1 + (Integer) this.theSampleList1.get(cnt);
			}
		}
		anAverage1 = (cnt > 0) ? anAverage1 / cnt : 0.0;

		double anAverage2 = 0.0;
		for (cnt = 0; cnt < aNumberOfSamples; cnt++) {
			if (this.theSampleList2.get(cnt) != null) {
				anAverage2 = anAverage2 + (Long) this.theSampleList2.get(cnt);
			}
		}
		anAverage2 = (cnt > 0) ? anAverage2 / cnt : 0.0;

		for (cnt = 0; cnt < aNumberOfSamples; cnt++) {
			if (this.theSampleList2.get(cnt) != null) {
				this.theSum2 = this.theSum2 + (Long) this.theSampleList2.get(cnt);
			}
		}

		double anAverage3 = 0.0;
		for (cnt = 0; cnt < this.theSampleList3.size(); cnt++) {
			if (this.theSampleList3.get(cnt) != null) {
				anAverage3 = anAverage3 + (Double) this.theSampleList3.get(cnt);
			}
		}
		anAverage3 = (cnt > 0) ? anAverage3 / cnt : 0.0;

		for (cnt = 0; cnt < this.theSampleList3.size(); cnt++) {
			if (this.theSampleList3.get(cnt) != null) {
				this.theSum3 = this.theSum3 + (Double) this.theSampleList3.get(cnt);
			}
		}

		// Overall throughput is bytes-so-far over time-so-far, and theSum3
		// accumulates from the start of the run - so the denominator has to be
		// measured from the start of the run too.
		//
		// It used to be measured from the FIRST evaluation call
		// (anEvalTime_ms - theEvalList1.get(0)), which left the first
		// interval's bytes in the numerator with none of its time in the
		// denominator: overall throughput came out roughly 11% high at 100ms
		// intervals over 1000ms. On the very first call theEvalList1 is still
		// empty, so the denominator was 0.0 and the first row of every
		// throughput file read "Infinity".
		double aTotalEvalTime_ms = anEvalTime_ms - evaluationStartTime_ms;

		double aTotalMbps = (aTotalEvalTime_ms > 0.0)
				? this.theSum3 / aTotalEvalTime_ms * 1000 * 8 / 1e6
				: 0.0;

		// Likewise the current interval: before the first evaluation the
		// interval runs from the start of the run, not from nothing. A zero
		// interval made the per-interval rate Infinity for the same reason.
		double intervall;
		if(!theEvalList1.isEmpty()){
			intervall = anEvalTime_ms-(Double)theEvalList1.get(theEvalList1.size()-1);
		} else {
			intervall = anEvalTime_ms - evaluationStartTime_ms;
		}
		
		this.theEvalList1.add(anEvalTime_ms);

//		if (this.theSampleList1.size() > 0) {
//			this.theEvalList2.add(this.theSampleList1.get(this.theSampleList1.size() - 1));
//		} else {
//			this.theEvalList2.add(Double.NaN);
//		}
		
		
		this.theEvalList3.add(aNumberOfSamples);
		this.theEvalList4.add(this.theSum1);
		this.theEvalList5.add(anAverage3);
		this.theEvalList6.add(this.theSum3);
		this.theEvalList7.add(aTotalMbps);
		double bytes = aNumberOfSamples*anAverage3;
		double mBit = bytes/1e6*8;
		double currentTP = (intervall > 0.0) ? mBit * (1 / (intervall / 1000)) : 0.0;

		writeOutput(currentTP);
		// The same row, drawn on the timeline page's Throughput plot.
		plot.JEStatPlots.row(this.toString(), anEvalTime_ms, currentTP, aNumberOfSamples);

		this.theSampleList1.clear();
		this.theSampleList2.clear();
		this.theSampleList3.clear();
		super.sampleMap = new HashMap<>();
	}

	private void writeOutput(double currentTP){
		//Clear old output
		this.output.clear();

		this.output.add(lastElement(this.theEvalList1).toString());	// time[ms]
		this.output.add(lastElement(this.theEvalList3).toString());	// #packets
		this.output.add(lastElement(this.theEvalList4).toString());	// overall #packets
		this.output.add(lastElement(this.theEvalList5).toString());	// avrg.packetsize[byte]
		this.output.add(lastElement(this.theEvalList6).toString());	// overall sum packetsize[byte]
		this.output.add(lastElement(this.theEvalList7).toString());	// thrpt overall[Mb/s]
		this.output.add(Double.toString(currentTP));			// thrpt last interval[Mb/s]

		super.write();
	}

}
