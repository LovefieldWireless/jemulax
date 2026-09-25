/*
 * 
 * This is Jemula.
 *
 *    Copyright (c) 2009 Stefan Mangold, Fabian Dreier, Stefan Schmid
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

package gui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;

import java.awt.event.AdjustmentEvent;
import java.awt.event.AdjustmentListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicScrollBarUI;

import kernel.JETime;

/**
 * The results window: a toolbar, the {@link JE802GuiTimePanel} timeline, a
 * status bar and a horizontal scrollbar.
 *
 * <p>Opened only when a scenario sets {@code showGui="true"}. Every scenario
 * the golden-master harness runs sets it to false, which is why nothing in
 * this package is covered by that harness and why the unit tests under
 * {@code test/gui} exist instead.
 *
 * <p>This class owns the Swing chrome and the light/dark theme; the timeline
 * owns what is drawn. Three details are easy to break:
 * <ul>
 *   <li>Toolbar buttons are explicitly non-focusable. If they take focus,
 *       the timeline stops receiving key events and every keyboard shortcut
 *       silently dies the first time a user clicks a button.</li>
 *   <li>The layout is manual ({@code setLayout(null)} plus a
 *       {@code componentResized} handler) rather than a layout manager, so
 *       the height constants at the top of the class and the arithmetic in
 *       that handler have to be kept consistent by hand.</li>
 *   <li>The scrollbar is repainted through a custom
 *       {@link javax.swing.plaf.basic.BasicScrollBarUI}. The platform
 *       look-and-feel ignores {@code setBackground} entirely, so that is the
 *       only way it actually follows the theme.</li>
 * </ul>
 */
public class JE802Gui extends JFrame {

	private static final long serialVersionUID = 1L;

	private JScrollPane jScrollPaneTime;

	private JScrollBar scrollBar;

	private int theGuiWidth = 1100;

	// Was 700 - a fixed height regardless of how many stations a scenario
	// actually has, so a 2-station demo opened with roughly 80% of the
	// window as dead empty space below the timeline. jScrollPaneTime
	// already grows a vertical scrollbar once content exceeds the
	// viewport (JE802GuiTimePanel.getVerticalPosition grows the panel's
	// own preferred size as stations are added), so a smaller default
	// costs nothing for scenarios with many stations and stops wasting
	// space for the common case of a handful.
	private int theGuiHeight = 420;

	private JE802GuiTimePanel timePanel;

	/** Latest frame end seen by the simulation thread, in ms. Only that thread touches it. */
	private int scrollBarMax = 0;

	/** The maximum the scrollbar should show next; written by the simulation thread, read on the EDT. */
	private final AtomicInteger pendingScrollBarMax = new AtomicInteger(0);

	/** Whether an update of the scrollbar maximum is already queued on the EDT. */
	private final AtomicBoolean scrollBarUpdateQueued = new AtomicBoolean(false);

	private JPanel toolbar;

	private JToggleButton backoffButton;

	private JToggleButton navButton;

	private JButton frameButton;

	private JButton channelButton;

	private JToggleButton themeButton;

	private JButton zoomInButton;

	private JButton zoomOutButton;

	private JLabel statusBar;
	private Timer statusBarTimer;

	// Was 30, then 42 once button padding grew. The extra +10 here is
	// margin below the button row, kept *inside* the toolbar's own panel
	// (as an empty border - see createToolbar()) rather than as a
	// separately-colored strip between the toolbar and the plot area: a
	// second color band there read as a stray near-black line in dark
	// mode (two very similar dark tones, not obviously "spacing"), not as
	// deliberate breathing room.
	private static final int TOOLBAR_HEIGHT = 52;
	private static final int TOOLBAR_BOTTOM_MARGIN = 10;
	private static final int SCROLLBAR_HEIGHT = 16;

	private static final int STATUS_BAR_HEIGHT = 24;

	{
		// Set Look & Feel
		try {
			switch (this.getOS()) {
			case WINDOWS:
				javax.swing.UIManager.setLookAndFeel("com.sun.java.swing.plaf.windows.WindowsLookAndFeel");
				break;
			case UNIX:
				javax.swing.UIManager.setLookAndFeel("com.sun.java.swing.plaf.gtk.GTKLookAndFeel");
				break;
			default:
				break;
			}
		} catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException e) {
			// Deliberately quiet, unlike the other catch blocks in this
			// codebase. A platform look-and-feel that isn't installed is an
			// ordinary, expected condition - the GTK L&F is absent on plenty
			// of Linux desktops, and Swing's cross-platform default is a
			// perfectly good fallback that the GUI is already themed against.
			// Dumping a stack trace for it trained everyone to ignore the
			// console on startup, which is where the errors that DO matter
			// appear.
			//
			// Narrowed from `catch (Exception e)` at the same time: that also
			// swallowed anything getOS() or the L&F's own initialization
			// threw, which are not benign and should not be silenced.
		}
	}

	public JE802Gui(String aScenario) {
		this.setMinimumSize(new Dimension(this.theGuiWidth, this.theGuiHeight));
		this.setPreferredSize(new Dimension(this.theGuiWidth, this.theGuiHeight));
		this.setTitle("Jemula802 emulation results. ( " + aScenario + " )");
		this.scrollBar = new JScrollBar();
		this.timePanel = new JE802GuiTimePanel(this.scrollBar);
		// Dark by default, to match the toolbar/status bar - the timeline
		// used to stay light while the toolbar/status bar/station chips
		// went dark, which read as two different apps stitched together
		// rather than one deliberate design. User-toggleable via the
		// toolbar (see themeButton below), since a fully dark canvas isn't
		// everyone's preference.
		this.timePanel.setBackground(this.timePanel.getGuiContext().canvasBackground());
		this.timePanel.setFont(new java.awt.Font("Trebuchet MS", 0, 16));
		this.jScrollPaneTime = new JScrollPane(this.timePanel);
		this.getContentPane().setLayout(null);
		this.toolbar = this.createToolbar();
		this.getContentPane().add(this.toolbar);
		this.getContentPane().add(this.jScrollPaneTime);
		this.jScrollPaneTime.setWheelScrollingEnabled(false);
		this.addKeyListener(this.timePanel);
		this.jScrollPaneTime.addMouseListener(this.timePanel);
		this.jScrollPaneTime.addMouseMotionListener(this.timePanel);
		this.jScrollPaneTime.addMouseWheelListener(this.timePanel);
		this.scrollBar.setMinimum(-10);
		this.scrollBar.setMaximum(0);
		this.scrollBar.setOrientation(JScrollBar.HORIZONTAL);
		this.getContentPane().add(scrollBar);

		this.statusBar = new JLabel();
		this.statusBar.setOpaque(true);
		this.statusBar.setBackground(this.toolbarBg());
		this.statusBar.setForeground(this.buttonText());
		this.statusBar.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.PLAIN, 12));
		this.statusBar.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 10, 0, 10));
		this.getContentPane().add(this.statusBar);
		// Addresses "no info on zoom, placement" - a status bar showing the
		// current visible time window and zoom level, since nothing else in
		// this GUI tells the user where in simulated time they're looking or
		// how zoomed in they are. Polled on a short timer rather than wired
		// into every one of the many pan/zoom call sites individually (mouse
		// drag, wheel x3 variants, keyboard x4, click-to-zoom, the scrollbar
		// listener) - simpler and can't miss a call site that forgets to
		// notify it.
		this.statusBarTimer = new Timer(150, e -> this.refreshStatusBar());
		this.statusBarTimer.start();
		this.refreshStatusBar();

		// Stop the polling timer on close - otherwise it keeps firing (and
		// keeps this JFrame reachable via the Timer's internal queue) even
		// after the window is gone.
		this.addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
				JE802Gui.this.statusBarTimer.stop();
			}
		});

		this.timePanel.setOnStateChanged(this::refreshToolbar);
		this.refreshToolbar();

		this.getContentPane().addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				Insets insets = JE802Gui.this.getInsets();
				int width = JE802Gui.this.getWidth() - insets.left - insets.right;
				JE802Gui.this.toolbar.setBounds(0, 0, width, TOOLBAR_HEIGHT);
				JE802Gui.this.jScrollPaneTime.setBounds(0, TOOLBAR_HEIGHT, width,
						JE802Gui.this.getHeight() - insets.top - insets.bottom - SCROLLBAR_HEIGHT - STATUS_BAR_HEIGHT
								- TOOLBAR_HEIGHT);
				JE802Gui.this.jScrollPaneTime.setViewportView(JE802Gui.this.timePanel);
				JE802Gui.this.statusBar.setBounds(0,
						JE802Gui.this.getHeight() - insets.bottom - insets.top - SCROLLBAR_HEIGHT - STATUS_BAR_HEIGHT,
						width, STATUS_BAR_HEIGHT);
				JE802Gui.this.scrollBar.setBounds(0,
						JE802Gui.this.getHeight() - insets.bottom - insets.top - SCROLLBAR_HEIGHT, width,
						SCROLLBAR_HEIGHT);
				JE802Gui.this.scrollBar.revalidate();
			}
		});

		this.scrollBar.addAdjustmentListener(new AdjustmentListener() {
			int last = -10;

			@Override
			public void adjustmentValueChanged(AdjustmentEvent e) {
				if (this.last == JE802Gui.this.scrollBar.getMaximum()) {
					double value = JE802Gui.this.scrollBar.getValue();
					double diff = value - JE802Gui.this.timePanel.getGuiContext().thePanel_min_ms;
					JE802Gui.this.timePanel.getGuiContext().thePanel_min_ms += diff;
					JE802Gui.this.timePanel.getGuiContext().thePanel_max_ms += diff;
					JE802Gui.this.timePanel.clampPanelMinTimeAndRepaint();
				} else {
					this.last = JE802Gui.this.scrollBar.getMaximum();
				}
			}
		});

	}

	public void addBackoff(JETime aStart, JETime aDur, int aSta, int anAC, String aWindow, int aCW, JETime aCWTime, int channel) {
		this.timePanel.addBackoff(aStart, aDur, aSta, anAC, aWindow, aCW, aCWTime, channel);
	}

	public int addFrame(JETime aStart, JETime aDur, int aChannel, int aSta, String aLabel, String a2ndLabel, String destLabel,
			int channel) {
		int time = (int) aStart.plus(aDur).getTimeMs();
		if (time > this.scrollBarMax) {
			this.scrollBarMax = time;
			this.pendingScrollBarMax.set(time);
			// Swing components belong to the EDT, and this runs on the
			// simulation thread for nearly every frame. At most one update is
			// queued at a time; it applies the latest maximum when it runs.
			if (this.scrollBarUpdateQueued.compareAndSet(false, true)) {
				SwingUtilities.invokeLater(() -> {
					this.scrollBarUpdateQueued.set(false);
					this.scrollBar.setMaximum(this.pendingScrollBarMax.get());
				});
			}
		}
		return this.timePanel.addFrame(aStart, aDur, aChannel, aSta, aLabel, a2ndLabel, destLabel, channel);
	}

	public void addLine(JETime aTime, Integer aSta, Integer anAC, String aColor, int channel) {
		this.timePanel.addLine(aTime, aSta, anAC, aColor, channel);
	}

	public void addNav(JETime aStart, JETime aDur, Integer aSta, Integer anAC, int channel) {
		this.timePanel.addNav(aStart, aDur, aSta, anAC, channel);
	}

	public void addText(JETime aTime, Integer aSta, String aText, int channel) {
		this.timePanel.addText(aTime, aSta, aText, channel);
	}

	public void changeFrameWidth(int index, JETime end) {
		this.timePanel.changeFrameWidth(index, end);
	}

	/**
	 * Builds the on-screen toggle-button row (additive alongside the existing
	 * B/N/F/C keyboard shortcuts - see GUIDE.md Phase 5 item (a): navigation
	 * and view toggles were keyboard-only and undiscoverable). Every button
	 * calls the exact same {@link JE802GuiTimePanel} method the corresponding
	 * key press does, so there is exactly one implementation of each toggle's
	 * behavior, not two that could drift apart.
	 *
	 * Buttons are explicitly non-focusable: clicking one must not steal
	 * keyboard focus away from the timeline, or every keyboard shortcut
	 * (already relied upon and documented in the wiki) would silently stop
	 * working the moment a user's mouse touches this toolbar.
	 */
	// Dark-theme toolbar palette.
	private static final Color TOOLBAR_BG_DARK = new Color(38, 42, 54);
	private static final Color BUTTON_OFF_BG_DARK = new Color(58, 63, 78);
	private static final Color BUTTON_TEXT_DARK = new Color(235, 236, 240);
	// Light-theme toolbar palette. The toolbar/status bar used to stay
	// permanently dark regardless of the canvas theme - fine when the
	// canvas was always dark too, but once the theme became a toggle,
	// picking "Light" still left a dark toolbar/status bar sitting on top
	// of a light canvas, recreating the exact "some things dark, some
	// light" inconsistency the whole unification pass was meant to fix.
	private static final Color TOOLBAR_BG_LIGHT = new Color(224, 226, 234);
	private static final Color BUTTON_OFF_BG_LIGHT = new Color(202, 205, 216);
	private static final Color BUTTON_TEXT_LIGHT = new Color(32, 34, 44);
	// The accent (a toggle's "on" state) is a blue that reads clearly
	// against both a light and a dark surface, so it doesn't need a
	// separate light/dark variant.
	private static final Color BUTTON_ON_BG = new Color(66, 133, 244);

	private Color toolbarBg() {
		return this.timePanel.isDarkMode() ? TOOLBAR_BG_DARK : TOOLBAR_BG_LIGHT;
	}

	private Color buttonOffBg() {
		return this.timePanel.isDarkMode() ? BUTTON_OFF_BG_DARK : BUTTON_OFF_BG_LIGHT;
	}

	private Color buttonText() {
		return this.timePanel.isDarkMode() ? BUTTON_TEXT_DARK : BUTTON_TEXT_LIGHT;
	}

	private JPanel createToolbar() {
		// Was FlowLayout(LEFT, 10, 4) with a (6,14,6,14) button border - felt
		// cramped with 5 buttons now on the bar. More breathing room on both
		// the inter-button gap and each button's own padding.
		JPanel bar = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 14, 6));
		bar.setBackground(this.toolbarBg());
		// Margin below the button row, in the toolbar's own background -
		// not a separate strip (see TOOLBAR_BOTTOM_MARGIN).
		bar.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 0, TOOLBAR_BOTTOM_MARGIN, 0));

		// Tooltips throughout: the toolbar labels name the keyboard shortcut
		// but not what the control actually shows, and a student meeting this
		// timeline for the first time has no other way to find out.
		this.backoffButton = new JToggleButton("Backoff (B)");
		this.backoffButton.setToolTipText("Show each station's backoff countdown - the blue bar is the "
				+ "full contention window, the lighter part is how much has elapsed.");
		this.backoffButton.addActionListener(e -> this.timePanel.toggleBackoffsWanted());

		this.navButton = new JToggleButton("NAV (N)");
		this.navButton.setToolTipText("Show NAV (network allocation vector) periods - how long a station defers because another station's frame reserved the medium.");
		this.navButton.addActionListener(e -> this.timePanel.toggleNavsWanted());

		this.frameButton = new JButton();
		this.frameButton.setToolTipText("Cycle how frames are drawn: filled and outlined, filled only, outline only, or hidden.");
		this.frameButton.addActionListener(e -> this.timePanel.cycleFrameDrawingState());

		this.channelButton = new JButton();
		this.channelButton.setToolTipText("Show only one radio channel at a time, or all of them. Alt+mouse wheel does the same.");
		this.channelButton.addActionListener(e -> this.timePanel.cycleChannel());

		this.themeButton = new JToggleButton();
		this.themeButton.setToolTipText("Switch the timeline between the dark and light colour schemes.");
		this.themeButton.addActionListener(e -> this.timePanel.toggleDarkMode());

		// Zoom was reachable only by keyboard (I/O/+/-) with nothing on
		// screen to reveal it. Added alongside the shortcuts, never
		// replacing them (GUIDE.md rule 5).
		this.zoomInButton = new JButton("Zoom + (I)");
		this.zoomInButton.setToolTipText("Zoom in around the centre of the view. Ctrl+mouse wheel zooms around the pointer instead.");
		this.zoomInButton.addActionListener(e -> {
			this.timePanel.getGuiContext().zoomInAboutCentre(this.timePanel.getWidth());
			this.timePanel.repaint();
		});
		this.zoomOutButton = new JButton("Zoom − (O)");
		this.zoomOutButton.setToolTipText("Zoom out around the centre of the view.");
		this.zoomOutButton.addActionListener(e -> {
			this.timePanel.getGuiContext().zoomOutAboutCentre(this.timePanel.getWidth());
			this.timePanel.repaint();
		});

		Font buttonFont = new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 13);
		for (javax.swing.AbstractButton b : new javax.swing.AbstractButton[] {
				this.backoffButton, this.navButton, this.frameButton, this.channelButton,
				this.zoomInButton, this.zoomOutButton, this.themeButton }) {
			b.setFocusable(false);
			b.setHorizontalTextPosition(SwingConstants.CENTER);
			b.setFont(buttonFont);
			b.setForeground(this.buttonText());
			b.setOpaque(true);
			b.setBorderPainted(false);
			b.setBorder(javax.swing.BorderFactory.createEmptyBorder(9, 18, 9, 18));
			bar.add(b);
		}
		return bar;
	}

	/** Syncs the toolbar buttons' selected/label/theme state from the timeline panel - called after any toggle, from either the keyboard or a button click (including the theme toggle itself). */
	private void refreshToolbar() {
		Color offBg = this.buttonOffBg();
		Color text = this.buttonText();
		this.toolbar.setBackground(this.toolbarBg());
		this.backoffButton.setSelected(this.timePanel.isBackoffsWanted());
		this.backoffButton.setBackground(this.timePanel.isBackoffsWanted() ? BUTTON_ON_BG : offBg);
		this.backoffButton.setForeground(text);
		this.navButton.setSelected(this.timePanel.isNavsWanted());
		this.navButton.setBackground(this.timePanel.isNavsWanted() ? BUTTON_ON_BG : offBg);
		this.navButton.setForeground(text);
		String[] frameStateLabels = {
				"Frames (F): filled+outline", "Frames (F): filled only", "Frames (F): outline only", "Frames (F): hidden" };
		this.frameButton.setText(frameStateLabels[this.timePanel.getFrameDrawingState()]);
		this.frameButton.setBackground(this.timePanel.getFrameDrawingState() == 3 ? offBg : BUTTON_ON_BG);
		this.frameButton.setForeground(text);
		int channel = this.timePanel.getCurrentChannel();
		this.channelButton.setText(channel == 0 ? "Channel (C): all" : "Channel (C): " + channel);
		this.channelButton.setBackground(channel == 0 ? offBg : BUTTON_ON_BG);
		this.channelButton.setForeground(text);
		// The zoom buttons are stateless (no on/off), but they still have to
		// follow the theme - refreshToolbar() is what re-colours everything
		// when the user flips it, and a button missing from here silently
		// keeps the previous theme's colours.
		this.zoomInButton.setBackground(offBg);
		this.zoomInButton.setForeground(text);
		this.zoomOutButton.setBackground(offBg);
		this.zoomOutButton.setForeground(text);
		this.themeButton.setText(this.timePanel.isDarkMode() ? "Theme: Dark" : "Theme: Light");
		this.themeButton.setSelected(this.timePanel.isDarkMode());
		this.themeButton.setBackground(this.timePanel.isDarkMode() ? BUTTON_ON_BG : offBg);
		this.themeButton.setForeground(text);
		this.statusBar.setBackground(this.toolbarBg());
		this.statusBar.setForeground(text);
		this.applyScrollBarTheme();
	}

	/** Updates the status bar text from the timeline's current pan/zoom state. Called on a timer - see the constructor. */
	private void refreshStatusBar() {
		JE802GuiContext ctx = this.timePanel.getGuiContext();
		if (ctx.thePanel_min_ms == null || ctx.thePanel_max_ms == null) {
			return;
		}
		this.statusBar.setText(String.format(
				"View: %.0f ms – %.0f ms  |  Zoom: %.1f px/ms  |  Drag to pan · Ctrl+wheel or click to zoom · Alt+wheel to switch channel",
				ctx.thePanel_min_ms, ctx.thePanel_max_ms, ctx.thePixel_per_ms));
	}

	// The platform (Windows) scroll bar L&F ignores setBackground/
	// setForeground entirely, which is why the scrollbar stayed a plain
	// white native control even after every other part of the window
	// picked up the dark/light theme. Installing a plain BasicScrollBarUI
	// (not OS-styled) is the only reliable way to actually recolor it, and
	// it also fits the flat, non-native styling already used for the
	// toolbar/frames/grid elsewhere in this pass.
	private void applyScrollBarTheme() {
		boolean dark = this.timePanel.isDarkMode();
		Color track = dark ? TOOLBAR_BG_DARK : TOOLBAR_BG_LIGHT;
		Color thumb = dark ? new Color(92, 98, 118) : new Color(160, 163, 176);
		this.scrollBar.setUI(new BasicScrollBarUI() {
			@Override
			protected void configureScrollBarColors() {
				this.trackColor = track;
				this.thumbColor = thumb;
			}

			@Override
			protected JButton createDecreaseButton(int orientation) {
				return zeroSizeButton();
			}

			@Override
			protected JButton createIncreaseButton(int orientation) {
				return zeroSizeButton();
			}

			private JButton zeroSizeButton() {
				JButton b = new JButton();
				b.setPreferredSize(new Dimension(0, 0));
				return b;
			}
		});
	}

	private OS getOS() {
		String os = System.getProperty("os.name").toLowerCase();
		if (os.contains("win")) {
			return OS.WINDOWS;
		} else if (os.contains("mac")) {
			return OS.OSX;
		} else {
			return OS.UNIX;
		}
	}

	private enum OS {
		WINDOWS, OSX, UNIX
	}
	
	public void setupStation(int number) {
		this.timePanel.setupStation(number);
	}

}
