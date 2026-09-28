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

import java.util.ArrayList;
import java.util.List;

/**
 * Several plots over the same time axis, one series each, drawn in the
 * browser on the run's timeline page: each sub-plot is a tab of its own,
 * titled "plot title: series title".
 *
 * <p>It used to open one JFreeChart window with the sub-plots stacked in it.
 * Algorithms use it exactly as before - create it, {@link #addSubPlot},
 * {@link #plot} - and each sub-plot hands its points to a
 * {@link JEMultiPlotter}; {@link #display()} is kept for them and opens
 * nothing. As before, sub-plots past the count given at creation are not
 * added, and points for a sub-plot that was not added are dropped.
 *
 * @author Laurent Zimmerli - laurentz@student.ethz.ch
 */
public class JESynchroPlotter {

	private final String plotTitle;
	private final int subPlotCount;
	private final String xAxisLabel;
	private final double duration;
	private final List<JEMultiPlotter> subPlots = new ArrayList<>();

	/**
	 * Create a plot which will be able to hold multiple sub-plots, each displaying a single data series.
	 *
	 * @param plotTitle    Title of the plot.
	 * @param subPlotCount Maximum number of sub-plots.
	 * @param xAxisLabel   Label of the time axis.
	 * @param duration     Range of the time axis.
	 */
	public JESynchroPlotter(String plotTitle, int subPlotCount, String xAxisLabel, double duration) {
		this.plotTitle = plotTitle == null ? "" : plotTitle;
		this.subPlotCount = subPlotCount;
		this.xAxisLabel = xAxisLabel;
		this.duration = duration;
	}

	/**
	 * Add a new sub-plot with dynamic y-axis range.
	 *
	 * @param seriesTitle Title of the data series of this sub-plot.
	 * @param yAxisLabel  Label of the y-axis.
	 */
	public void addSubPlot(String seriesTitle, String yAxisLabel) {
		this.addSubPlot(seriesTitle, yAxisLabel, 0.0, 0.0);
	}

	/**
	 * Add a new sub-plot with fixed y-axis range.
	 *
	 * @param seriesTitle Title of the data series of this sub-plot.
	 * @param yAxisLabel  Label of the y-axis.
	 * @param yMin        Minimum y value.
	 * @param yMax        Maximum y value.
	 */
	public synchronized void addSubPlot(String seriesTitle, String yAxisLabel, double yMin, double yMax) {
		if (this.subPlots.size() < this.subPlotCount) {
			String title = this.plotTitle.isEmpty() ? seriesTitle : this.plotTitle + ": " + seriesTitle;
			this.subPlots.add(new JEMultiPlotter(title, seriesTitle, this.xAxisLabel, yAxisLabel, this.duration, true,
					yMin, yMax));
		}
	}

	/** Kept for algorithms written when the plot was a window; the page shows every plot. */
	public void display() {
	}

	/**
	 * Plot a given value at a given time in a specified sub-plot.
	 *
	 * @param time      Time at which the value should be plotted.
	 * @param value     The value to be plotted.
	 * @param plotIndex The sub-plot to which the value should be plotted.
	 */
	public synchronized void plot(double time, double value, int plotIndex) {
		if (plotIndex >= 0 && plotIndex < this.subPlots.size()) {
			this.subPlots.get(plotIndex).plot(time, value, 0);
		}
	}
}
