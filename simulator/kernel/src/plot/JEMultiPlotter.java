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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A plot with one or more series in one plot area, drawn in the browser on
 * the run's timeline page (Plots), next to the packet timeline.
 *
 * <p>It used to open a JFreeChart window. Algorithms use it exactly as
 * before - create it, {@link #addSeries}, {@link #plot} - and it records the
 * points instead; {@link #display()} is kept for them and opens nothing.
 * Every plotter created in a run is listed by {@link JEPlots}, which the
 * timeline recorder writes out with the timeline.
 *
 * @author Laurent Zimmerli - laurentz@student.ethz.ch
 */
public class JEMultiPlotter {

	/** The title of the plot. */
	private final String plotTitle;

	/** X-axis label (time axis). */
	private final String xAxisLabel;

	/** Y-axis label. */
	private final String yAxisLabel;

	/** Duration of the plot area, in the units of the x axis. */
	private final double duration;

	/** Show the legend on the plot. */
	private final boolean showLegend;

	/** The y axis range; fixed only when {@link #hasFixedYRange()}. */
	private final double yMin;
	private final double yMax;

	private final List<Series> series = new ArrayList<>();

	/**
	 * Create a plotter with multiple data series and dynamic range. The first series is provided upon creation.
	 * Additional series can be added.
	 *
	 * @param plotTitle   Title of the plot.
	 * @param seriesTitle Title of the first series.
	 * @param xAxisLabel  Label of the x axis (time axis).
	 * @param yAxisLabel  Label of the y axis.
	 * @param duration    Duration of the plot area.
	 * @param showLegend  Show the legend on the plot?
	 */
	public JEMultiPlotter(String plotTitle, String seriesTitle, String xAxisLabel, String yAxisLabel, double duration,
			boolean showLegend) {
		this(plotTitle, seriesTitle, xAxisLabel, yAxisLabel, duration, showLegend, 0.0, 0.0);
	}

	/**
	 * Create a plotter with multiple data series and a fixed range of the y axis.
	 *
	 * @param plotTitle   Title of the plot.
	 * @param seriesTitle Title of the first series.
	 * @param xAxisLabel  Label of the x axis (time axis).
	 * @param yAxisLabel  Label of the y axis.
	 * @param duration    Duration of the plot area.
	 * @param showLegend  Show the legend on the plot?
	 * @param yMin        Minimum value of the y axis.
	 * @param yMax        Maximum value of the y axis.
	 */
	public JEMultiPlotter(String plotTitle, String seriesTitle, String xAxisLabel, String yAxisLabel, double duration,
			boolean showLegend, double yMin, double yMax) {
		this.plotTitle = plotTitle == null ? "" : plotTitle;
		this.xAxisLabel = xAxisLabel == null ? "" : xAxisLabel;
		this.yAxisLabel = yAxisLabel == null ? "" : yAxisLabel;
		this.duration = duration;
		this.showLegend = showLegend;
		this.yMin = yMin;
		this.yMax = yMax;
		this.addSeries(seriesTitle);
		JEPlots.register(this);
	}

	/**
	 * Add an additional series to the plot.
	 *
	 * @param seriesTitle The title of the series.
	 */
	public synchronized void addSeries(String seriesTitle) {
		this.series.add(new Series(seriesTitle == null ? "" : seriesTitle));
	}

	/** Kept for algorithms written when each plotter was its own window; the page shows every plotter. */
	public void display() {
	}

	/**
	 * Plot a given value at a given time in a specified series.
	 *
	 * @param time        The time at which the value should be plotted (x-value).
	 * @param value       The value to be plotted.
	 * @param seriesIndex The index of the series to which the value belongs.
	 */
	public synchronized void plot(double time, double value, int seriesIndex) {
		this.series.get(seriesIndex).add(time, value);
	}

	/** Like {@link #plot}, but a series' last point at this same time is moved to the value instead. */
	synchronized void plotOrUpdate(double time, double value, int seriesIndex) {
		Series one = this.series.get(seriesIndex);
		if (one.size() > 0 && one.x(one.size() - 1) == time) {
			one.setLast(value);
		} else {
			one.add(time, value);
		}
	}

	public String getTitle() {
		return this.plotTitle;
	}

	public String getXAxisLabel() {
		return this.xAxisLabel;
	}

	public String getYAxisLabel() {
		return this.yAxisLabel;
	}

	public double getDuration() {
		return this.duration;
	}

	public boolean isShowLegend() {
		return this.showLegend;
	}

	/** Whether the y axis is fixed to yMin..yMax (two finite bounds, the upper above the lower). */
	public boolean hasFixedYRange() {
		return Double.isFinite(this.yMin) && Double.isFinite(this.yMax) && this.yMax > this.yMin;
	}

	public double getYMin() {
		return this.yMin;
	}

	public double getYMax() {
		return this.yMax;
	}

	/** The series, in the order they were added. */
	public synchronized List<Series> getSeries() {
		return Collections.unmodifiableList(new ArrayList<>(this.series));
	}

	/** One named series of points, in the order they were plotted. */
	public static final class Series {
		private final String name;
		private double[] xs = new double[64];
		private double[] ys = new double[64];
		private int size;

		Series(String name) {
			this.name = name;
		}

		private synchronized void add(double x, double y) {
			if (this.size == this.xs.length) {
				this.xs = Arrays.copyOf(this.xs, this.size * 2);
				this.ys = Arrays.copyOf(this.ys, this.size * 2);
			}
			this.xs[this.size] = x;
			this.ys[this.size] = y;
			this.size++;
		}

		private synchronized void setLast(double y) {
			this.ys[this.size - 1] = y;
		}

		public String getName() {
			return this.name;
		}

		public synchronized int size() {
			return this.size;
		}

		public synchronized double x(int i) {
			return this.xs[i];
		}

		public synchronized double y(int i) {
			return this.ys[i];
		}
	}
}
