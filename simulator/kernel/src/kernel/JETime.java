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

package kernel;


/**
 * An immutable point in (or duration of) simulated time.
 *
 * <p>Internally stored in <b>microseconds</b> as a {@code long} - not
 * documented anywhere else in the class, so noted here: {@link #JETime(double)}
 * takes milliseconds and multiplies by 1000 to get microseconds;
 * {@link #getTimeMs()} divides by 1,000 to get back to milliseconds;
 * {@link #getTimeS()} divides by 1,000,000 to get seconds. Every arithmetic
 * method ({@link #plus}, {@link #minus}, {@link #times}) returns a new
 * instance rather than mutating this one.
 *
 * @author Stefan Mangold
 */
public final class JETime implements Comparable<JETime> {

	private long time;

	public JETime() {
		this.time = 0;
	}

	/**
	 * @param aTime
	 */
	public JETime(JETime aTime) {
		this.time = aTime.time;
	}

	/**
	 * @param aTime time in MILLISECONDS. Stored internally as an integral
	 *              number of microseconds, so anything finer than 1 us is
	 *              truncated - {@code new JETime(Double.MIN_VALUE)} is
	 *              therefore exactly zero, not an epsilon.
	 */
	public JETime(double aTime) {
		this.time = (long)(aTime*1000);
	}
	
	public JETime(long aTime) {
		this.time = aTime;
	}

	/**
	 * @param aTime
	 * @return time
	 */
	public boolean isEarlierThan(JETime aTime) {
		return this.compareTo(aTime) < 0;
	}
	
	public boolean isEarlierEqualThan(JETime aTime) {
		return this.compareTo(aTime) <= 0;
	}

	/**
	 * @param aTime
	 * @return boolean
	 */
	public boolean isLaterThan(JETime aTime) {
		return this.compareTo(aTime) > 0;
	}
	
	public boolean isLaterEqualThan(JETime aTime) {
		return this.compareTo(aTime) >= 0;
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see jemula.kernel.JEmula#get(java.lang.String)
	 */
	
	public double getTimeMs() {
		return this.time/1000.0;
	}
	
	public long getTime(){
		return this.time;
	}
	
	public double getTimeS() {
		return this.time / 1000000.0;
	}

	public void setTime(long time) {
		this.time = time;
	}

	public void setTime(Double time) {
		this.time = (long)(time*1000);
	}
	
	/**
	 * @param aTime1
	 * @return time
	 */
	public JETime plus(JETime aTime1) {
		return new JETime(this.time + aTime1.getTime());
	}

	/**
	 * @param aFactor
	 * @return time
	 */
	public JETime times(long aFactor) {
		return new JETime(this.time*aFactor);
	}

	/**
	 * @param aTime1
	 * @return time
	 */
	public JETime minus(JETime aTime1) {
		return new JETime(this.time-aTime1.getTime());
	}

	public long dividedby(JETime aTime1) {
		return this.time/aTime1.getTime();
	}

	/**
	 * @param aTime1
	 * @param aTime2
	 * @return time
	 */
	public static JETime add(JETime aTime1, JETime aTime2) {
		return new JETime(aTime1.getTime()+aTime2.getTime());
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see java.lang.Object#toString()
	 */
	@Override
	public String toString() {
		return String.format("%.3f",this.getTimeMs())+" ms";
	}

	@Override
	public int compareTo(JETime aTime) {
		return Long.compare(this.time, aTime.time);
	}

}
