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

import java.util.Random;

import kernel.JEmula;

/**
 * @author Stefan Mangold (debugged by S. Geiger & M. Imhof)
 * 
 */
public final class JERandomVar extends JEmula {

	private String theDistr;

	private double theMin;

	private double theMean;

	private double theMax;


	/**
	 * <b>The fourth argument is a MEAN, not a maximum.</b> This is the single
	 * most misread thing in the kernel and it is worth stating loudly.
	 *
	 * <p>For {@code "Uniform"}/{@code "UniformInt"} the constructor derives
	 * {@code theMax = aMeanValue * 2}, so a caller wanting values spread over
	 * {@code [0, N)} passes {@code N/2}. Callers therefore contain
	 * expressions like {@code new JERandomVar(gen, "Uniform", 0.0, CW / 2.0)}
	 * and {@code max_packet_size / 2.0}, both of which look at a glance like
	 * someone halving a range by mistake.
	 *
	 * <p>That misreading has actually happened: an earlier cleanup pass
	 * recorded the 802.11 backoff draw as "a deliberate deviation from the
	 * standard, drawing from Uniform(0, CW/2) rather than Uniform(0, CW)"
	 * and wrote that into both the code and the project plan. It was wrong -
	 * the draw is over {@code [0, CW)}, exactly as the standard requires -
	 * and the comment was left sitting in a file students read to learn how
	 * 802.11 backoff works.
	 *
	 * <p>Note also that {@code theMax} is derived from the mean alone and
	 * ignores {@code aMinValue}, so a non-zero minimum shifts the realised
	 * mean to {@code aMeanValue + aMinValue / 2}. Legacy callers use {@code 0.0}.
	 * Traffic generators with an explicit
	 * minimum intentionally pass half their desired upper bound to preserve
	 * this constructor contract; their arrival mean uses the true size mean.
	 *
	 * @param aGenerator   shared RNG; passing the simulation's single
	 *                     generator is what keeps runs reproducible
	 * @param aDistribution {@code "Uniform"}, {@code "UniformInt"} or
	 *                     {@code "NegExp"}
	 * @param aMinValue    lower bound of the range
	 * @param aMeanValue   the MEAN - see above, not the maximum
	 */
	public JERandomVar(Random aGenerator, String aDistribution, double aMinValue, double aMeanValue) {

		this.theUniqueRandomGenerator = aGenerator;

		this.theDistr = aDistribution;

		this.theMin = aMinValue;
		this.theMean = aMeanValue;
		if (this.theDistr.equals("NegExp")) {
			this.theMax = this.theMean * 1000.0; // approximation
		} else if (this.theDistr.equals("Uniform") | this.theDistr.equals("UniformInt")) {
			this.theMax = this.theMean * 2;

		} else {
			this.error("WARNING: unknown distribution '" + aDistribution + "' !!!");
		}
		// The original author left a TODO here: "If theMean < 0, then it can
		// be that theMax < theMin. Investigate if this needs to be changed."
		//
		// It does. Because theMax is derived from the mean, a negative mean
		// inverts the range, and nextvalue() then draws from a span that runs
		// backwards - returning negative packet sizes and negative
		// interarrival times. Those do not fail where they are produced; they
		// fail much later and much less legibly, as a negative transmission
		// duration that trips JEEventScheduler's "time already ahead of event
		// time" guard, with nothing pointing back at the scenario attribute
		// that caused it.
		//
		// No scenario in this repository reaches this - every packet size and
		// window in them is positive - so this is a guard on malformed input
		// rather than a live fix. Failing at construction names the problem
		// while the offending value is still in hand.
		if (this.theMax < this.theMin) {
			this.error("distribution '" + aDistribution + "' with min " + aMinValue
					+ " and mean " + aMeanValue + " gives an inverted range [" + this.theMin
					+ ", " + this.theMax + "] - a mean below the minimum cannot be sampled");
		}
	}

	/**
	 * @param aCbrDistribution
	 * @param aMeanValue
	 */
	public JERandomVar(String aCbrDistribution, double aMeanValue) {

		this.theDistr = aCbrDistribution;

		if (this.theDistr.equals("cbr")) {
			this.theMin = 0;
			this.theMean = aMeanValue;
			this.theMax = 0;

		} else {
			this.error("WARNING: unknown distribution '" + aCbrDistribution + "', eventually wrong constructor !!!");
		}
	}

	/**
	 * @param aRand
	 * @return Double
	 */
	private double uniform(double aRand) {
		return aRand * (this.theMax - this.theMin) + this.theMin;
	}

	/**
	 * @param aRand
	 * @return Double
	 */
	private double negexp(double aRand) {
		return Math.min(-Math.log(1 - aRand) * this.theMean, this.theMax);
	}

	/**
	 * @return next value
	 */
	public double nextvalue() {
		if (this.theDistr.equals("NegExp")) {
			double val = this.negexp(theUniqueRandomGenerator.nextDouble());
			return (val);

		} else if (this.theDistr.equals("Uniform")) {
			double nextDouble = this.uniform(theUniqueRandomGenerator.nextDouble());

			return nextDouble;

		} else if (this.theDistr.equals("UniformInt")) {
			return (int) this.uniform(theUniqueRandomGenerator.nextDouble());
			
		} else if (this.theDistr.equals("cbr")) {
			return (this.theMean);
		} else {
			this.message("WARNING: unknown distribution !!!", 10);
			return 0.0;
		}
	}
}
