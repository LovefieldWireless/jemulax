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

package plot;

/**
 * A plot with a single series, drawn in the browser on the run's timeline
 * page as a tab of its own, titled with the series.
 *
 * <p>It used to open a JFreeChart window. Algorithms use it exactly as
 * before - create it, {@link #plot} - and it hands the points to a
 * {@link JEMultiPlotter} with one series; {@link #display()} is kept for
 * them and opens nothing.
 *
 * @author Laurent Zimmerli - laurentz@student.ethz.ch
 */
public class JEPlotter {

	private final JEMultiPlotter plotter;

	/**
	 * Create a simple plotter with automatic range.
	 *
	 * @param seriesTitle The title of the data series.
	 * @param xAxisLabel  The label of the x-axis (time axis).
	 * @param yAxisLabel  The label of the y-axis.
	 * @param duration    The time span which is covered by the x-axis.
	 * @param showLegend  Display the legend on the plot?
	 */
	public JEPlotter(String seriesTitle, String xAxisLabel, String yAxisLabel, double duration, boolean showLegend) {
		this(seriesTitle, xAxisLabel, yAxisLabel, duration, showLegend, 0.0, 0.0);
	}

	/**
	 * Create a simple plotter with defined range.
	 *
	 * @param seriesTitle The title of the data series.
	 * @param xAxisLabel  The label of the x-axis (time axis).
	 * @param yAxisLabel  The label of the y-axis.
	 * @param duration    The time span which is covered by the x-axis.
	 * @param showLegend  Display the legend on the plot?
	 * @param yMin        Fixed minimum value of the y axis.
	 * @param yMax        Fixed maximum value of the y axis.
	 */
	public JEPlotter(String seriesTitle, String xAxisLabel, String yAxisLabel, double duration, boolean showLegend,
			double yMin, double yMax) {
		this.plotter = new JEMultiPlotter(seriesTitle, seriesTitle, xAxisLabel, yAxisLabel, duration, showLegend,
				yMin, yMax);
	}

	/** Kept for algorithms written when the plot was a window; the page shows every plot. */
	public void display() {
	}

	/**
	 * Plot a given value at a given time.
	 *
	 * @param time  The time at which the value should be plotted.
	 * @param value The value to be plotted.
	 */
	public void plot(double time, double value) {
		this.plotter.plot(time, value, 0);
	}
}
