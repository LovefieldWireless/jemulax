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
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;

import java.awt.event.AdjustmentEvent;
import java.awt.event.AdjustmentListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import java.awt.BorderLayout;
import java.awt.FlowLayout;

import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicScrollBarUI;

import kernel.JETime;

/**
 * The results window: a toolbar, the {@link JE802GuiTimePanel} timeline with
 * a floating zoom control on top of it, and a horizontal scrollbar.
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
 *   <li>The chrome is laid out by {@link java.awt.BorderLayout}, and the
 *       toolbar reports its own wrapped height. Do not pin that height to a
 *       constant again: a toolbar that wraps without telling its parent is
 *       how the buttons ended up drawn underneath the plot.</li>
 *   <li>The zoom control lives in the frame's {@link javax.swing.JLayeredPane},
 *       not beside the plot. An overlapping sibling in the same container
 *       gets painted over by whatever repaints beneath it.</li>
 *   <li>The scrollbar is repainted through a custom
 *       {@link javax.swing.plaf.basic.BasicScrollBarUI}. The platform
 *       look-and-feel ignores {@code setBackground} entirely, so that is the
 *       only way it actually follows the theme.</li>
 * </ul>
 */
public class JE802Gui extends JFrame implements JE802TimelineSink {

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

	private int scrollBarMax = 0;

	private JPanel toolbar;

	private JToggleButton backoffButton;

	private JToggleButton navButton;

	private JButton frameButton;

	private JButton channelButton;

	private JToggleButton themeButton;

	private JButton zoomInButton;

	private JButton zoomOutButton;

	private JButton infoButton;

	// The two halves of the toolbar. Controls that say what is *drawn* stay
	// left; the two that change how it *looks*, plus help, sit right - so
	// the left group reads as "the data" and the right as "the view".
	private JPanel toolbarLeft;
	private JPanel toolbarRight;

	// Zoom controls live on top of the plot rather than on the toolbar:
	// they act on what you are looking at, and putting them over it keeps
	// the pointer where the content is.
	// Custom window chrome. The OS title bar cannot be recoloured from
	// Swing, so the frame is undecorated and the title bar is ours - see
	// createTitleBar().
	private JPanel shellPanel;

	private JPanel chromePanel;

	private JPanel titleBar;
	private JLabel titleLabel;
	private JButton minimiseButton;
	private JButton maximiseButton;
	private JButton closeButton;

	private JPanel zoomOverlay;
	private JLabel zoomLabel;
	private Timer zoomLabelTimer;

	// Only the fallback used before the toolbar has ever been sized - its
	// real height comes from Toolbar.getPreferredSize(), computed per width
	// so a wrapped second row is never overlapped by the plot.
	//
	// TOOLBAR_BOTTOM_MARGIN is margin below the button row kept *inside*
	// the toolbar's own panel rather than as a separately-colored strip
	// between the toolbar and the plot: a second color band there read as a
	// stray near-black line in dark mode (two very similar dark tones, not
	// obviously "spacing"), not as deliberate breathing room.
	private static final int TOOLBAR_HEIGHT = 52;
	private static final int TOOLBAR_BOTTOM_MARGIN = 10;
	private static final int SCROLLBAR_HEIGHT = 16;
	// Gap kept between the left and right button groups before the toolbar
	// gives up on one row and wraps.
	private static final int TOOLBAR_GROUP_GAP = 24;
	/** Inset of the floating zoom control from the plot's bottom-right corner. */
	private static final int PLOT_OVERLAY_MARGIN = 14;
	/** Grab band around the window edge for resizing, in pixels. */
	private static final int RESIZE_EDGE = 6;
	private static final int ZONE_NORTH = 1;
	private static final int ZONE_SOUTH = 2;
	private static final int ZONE_WEST = 4;
	private static final int ZONE_EAST = 8;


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
		// The minimum used to equal the opening size, so the window could not
		// be made any narrower than it opened - which also meant the toolbar
		// could never reach the width where it wraps. Small enough here that
		// the layout has to cope, and it does: the bar takes as many rows as
		// it needs and the plot starts below them.
		this.setMinimumSize(new Dimension(360, 240));
		this.setPreferredSize(new Dimension(this.theGuiWidth, this.theGuiHeight));
		this.setTitle("Jemula802 emulation results. ( " + aScenario + " )");
		// Undecorated so the title bar follows the theme like everything
		// else. Trade-off worth naming: this gives up the OS title bar, and
		// with it Aero Snap and the system menu. Dragging, double-click to
		// maximise and edge-resizing are reimplemented below; snapping is
		// not.
		this.setUndecorated(true);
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
		// BorderLayout, not the hand-rolled null layout this used to have.
		// The old version positioned all four pieces by arithmetic against a
		// fixed toolbar height, which is how toolbar buttons ended up drawn
		// underneath the plot: the bar wrapped, the arithmetic did not know,
		// and the overflow row went behind. NORTH asks the toolbar how tall
		// it wants to be at the current width (Toolbar.getPreferredSize) and
		// gives it exactly that, so wrapping can never be overlapped.
		this.getContentPane().setLayout(new BorderLayout());
		this.toolbar = this.createToolbar();
		this.titleBar = this.createTitleBar(aScenario);
		// chrome holds everything below the title bar. The shell around it
		// keeps a few pixels of margin on three sides that belong to no
		// child, which is what gives the resize handler something to
		// receive mouse events on.
		JPanel chrome = new JPanel(new BorderLayout());
		chrome.setOpaque(false);
		chrome.add(this.toolbar, BorderLayout.NORTH);
		chrome.add(this.jScrollPaneTime, BorderLayout.CENTER);
		this.chromePanel = chrome;
		JPanel shell = new JPanel(new BorderLayout());
		// A grab band on all four sides, the top one included - without it
		// the title bar reaches the very top edge and the window cannot be
		// resized upwards at all. Painted in the title bar's colour (see
		// refreshToolbar) so it reads as a thin window border rather than a
		// stray strip above the header.
		shell.setBorder(BorderFactory.createEmptyBorder(RESIZE_EDGE, RESIZE_EDGE, RESIZE_EDGE, RESIZE_EDGE));
		this.shellPanel = shell;
		shell.add(this.titleBar, BorderLayout.NORTH);
		shell.add(chrome, BorderLayout.CENTER);
		this.installResizeSupport(shell);
		this.getContentPane().add(shell, BorderLayout.CENTER);
		this.jScrollPaneTime.setWheelScrollingEnabled(false);
		this.addKeyListener(this.timePanel);
		this.jScrollPaneTime.addMouseListener(this.timePanel);
		this.jScrollPaneTime.addMouseMotionListener(this.timePanel);
		this.jScrollPaneTime.addMouseWheelListener(this.timePanel);
		this.scrollBar.setMinimum(-10);
		this.scrollBar.setMaximum(0);
		this.scrollBar.setOrientation(JScrollBar.HORIZONTAL);
		this.scrollBar.setPreferredSize(new Dimension(0, SCROLLBAR_HEIGHT));
		this.chromePanel.add(this.scrollBar, BorderLayout.SOUTH);

		// The window used to carry a full-width status strip along the
		// bottom reading "View: x ms - y ms | Zoom: n px/ms | Drag to pan -
		// Ctrl+wheel or click to zoom - Alt+wheel to switch channel". Two
		// different things were stapled together there: live state, which
		// belongs next to what it describes, and a list of hints, which is
		// read once and then occupies a row of the window forever. The
		// state moved onto the plot (createZoomOverlay) and the hints
		// behind the "?" button, leaving only the drag bar below the plot.
		this.zoomOverlay = this.createZoomOverlay();
		// The layered pane, NOT the content pane. As a sibling of the plot it
		// was an overlapping component in the same container, and Swing lets
		// the plot repaint straight over it - which is exactly what happened
		// while panning: the readout and both zoom buttons were painted out
		// and never came back. PALETTE_LAYER sits above the content pane
		// entirely, so a repaint underneath can no longer erase it.
		this.getLayeredPane().add(this.zoomOverlay, JLayeredPane.PALETTE_LAYER);
		// Keep it pinned to the plot's bottom-right corner as that moves.
		this.jScrollPaneTime.addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				JE802Gui.this.positionZoomOverlay();
			}

			@Override
			public void componentMoved(ComponentEvent e) {
				JE802Gui.this.positionZoomOverlay();
			}
		});

		// Polled on a short timer rather than wired into every one of the
		// many pan/zoom call sites individually (mouse drag, wheel x3
		// variants, keyboard x4, click-to-zoom, the scrollbar listener) -
		// simpler and can't miss a call site that forgets to notify it.
		this.zoomLabelTimer = new Timer(150, e -> this.refreshZoomLabel());
		this.zoomLabelTimer.start();
		this.refreshZoomLabel();

		// Stop the polling timer on close - otherwise it keeps firing (and
		// keeps this JFrame reachable via the Timer's internal queue) even
		// after the window is gone.
		this.addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
				JE802Gui.this.zoomLabelTimer.stop();
			}
		});

		this.installKeyBindings();
		this.timePanel.setOnStateChanged(this::refreshToolbar);
		this.refreshToolbar();

		this.getContentPane().addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				// BorderLayout places the toolbar/plot/scrollbar itself; only
				// the free-floating overlay still needs placing by hand.
				JE802Gui.this.positionZoomOverlay();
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
			this.scrollBar.setMaximum(time);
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

	// Mid grey: readable against both the light and the dark toolbar
	// backgrounds, while clearly not the live button text of either.
	private static final Color BUTTON_DISABLED_TEXT = new Color(130, 130, 130);

	/** Corner radius shared by every pill-shaped control in the chrome. */
	private static final int CHIP_ARC = 16;

	/**
	 * Flat pill buttons, drawn by hand.
	 *
	 * <p>Swing's stock button is a bevelled grey rectangle from the platform
	 * look-and-feel, which is why this toolbar previously had to set
	 * {@code setOpaque(true)} and {@code setBorderPainted(false)} on every
	 * button just to get a flat colour block - square corners, no hover
	 * feedback, and no indication a control is even clickable until you try
	 * it. Painting the background here instead gives rounded corners, a
	 * hover state and a pressed state, and keeps light and dark looking like
	 * the same design rather than two.
	 */
	private interface Chip {
		void setHovered(boolean hovered);
	}

	private static final class ChipButton extends JButton implements Chip {
		private static final long serialVersionUID = 1L;
		private transient boolean hovered;

		@Override
		public void setHovered(boolean hovered) {
			this.hovered = hovered;
		}

		@Override
		protected void paintComponent(Graphics g) {
			paintChip(g, this, this.hovered);
			super.paintComponent(g);
		}
	}

	private static final class ChipToggleButton extends JToggleButton implements Chip {
		private static final long serialVersionUID = 1L;
		private transient boolean hovered;

		private ChipToggleButton(String text) {
			super(text);
		}

		@Override
		public void setHovered(boolean hovered) {
			this.hovered = hovered;
		}

		@Override
		protected void paintComponent(Graphics g) {
			paintChip(g, this, this.hovered);
			super.paintComponent(g);
		}
	}

	/** Close button's hover colour - the one control that warns before it acts. */
	private static final Color CLOSE_HOVER_BG = new Color(196, 43, 43);

	/**
	 * Small icon buttons - window controls and the zoom pair - drawn as
	 * vectors rather than typed as characters.
	 *
	 * <p>These were text glyphs ("\u2013", "\u25a1", "\u2715", "\u2212") in
	 * a UI font chosen for reading words. Whether any given character exists
	 * in that font is not something this code gets to assume: the close
	 * cross rendered as a tofu box, and the rest sat at different optical
	 * weights and baselines because they are characters, not icons. U+2212
	 * MINUS SIGN on the zoom control is the same gamble. Two lines of
	 * Graphics2D per glyph is more reliable and more even.
	 */
	private final class GlyphButton extends JButton implements Chip {

		private static final long serialVersionUID = 1L;

		private static final int MINIMISE = 0;
		private static final int MAXIMISE = 1;
		private static final int CLOSE = 2;
		private static final int PLUS = 3;
		private static final int MINUS = 4;

		private final int kind;
		private transient boolean hovered;

		private GlyphButton(int kind, int width, int height) {
			this.kind = kind;
			this.setPreferredSize(new Dimension(width, height));
		}

		@Override
		public void setHovered(boolean hovered) {
			this.hovered = hovered;
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

				Color base = this.getBackground();
				Color ink = this.getForeground();
				if (this.getModel().isPressed()) {
					base = this.kind == CLOSE ? shade(CLOSE_HOVER_BG, -0.15) : shade(base, -0.12);
					ink = this.kind == CLOSE ? Color.WHITE : ink;
				} else if (this.hovered) {
					base = this.kind == CLOSE ? CLOSE_HOVER_BG : shade(base, 0.16);
					ink = this.kind == CLOSE ? Color.WHITE : ink;
				}
				g2.setColor(base);
				g2.fillRoundRect(0, 0, this.getWidth(), this.getHeight(), CHIP_ARC, CHIP_ARC);

				g2.setColor(ink);
				g2.setStroke(new java.awt.BasicStroke(1.3f, java.awt.BasicStroke.CAP_ROUND,
						java.awt.BasicStroke.JOIN_ROUND));
				// Half-pixel offsets so a 1.3px stroke lands on the pixel
				// grid instead of straddling it and blurring.
				double cx = this.getWidth() / 2.0;
				double cy = this.getHeight() / 2.0;
				int r = 4;
				switch (this.kind) {
				case MINIMISE:
					g2.draw(new java.awt.geom.Line2D.Double(cx - r, cy + 0.5, cx + r, cy + 0.5));
					break;
				case MAXIMISE:
					if (JE802Gui.this.isMaximised()) {
						// Restore: two overlapping frames, same as every
						// other window manager draws it.
						g2.draw(new java.awt.geom.Rectangle2D.Double(cx - r + 2.5, cy - r - 0.5, 2.0 * r - 1, 2.0 * r - 1));
						g2.setColor(base);
						g2.fill(new java.awt.geom.Rectangle2D.Double(cx - r - 0.5, cy - r + 2.5, 2.0 * r, 2.0 * r));
						g2.setColor(ink);
						g2.draw(new java.awt.geom.Rectangle2D.Double(cx - r - 0.5, cy - r + 2.5, 2.0 * r - 1, 2.0 * r - 1));
					} else {
						g2.draw(new java.awt.geom.Rectangle2D.Double(cx - r + 0.5, cy - r + 0.5, 2.0 * r - 1, 2.0 * r - 1));
					}
					break;
				case CLOSE:
					g2.draw(new java.awt.geom.Line2D.Double(cx - r, cy - r, cx + r, cy + r));
					g2.draw(new java.awt.geom.Line2D.Double(cx + r, cy - r, cx - r, cy + r));
					break;
				case PLUS:
					g2.draw(new java.awt.geom.Line2D.Double(cx - r, cy + 0.5, cx + r, cy + 0.5));
					g2.draw(new java.awt.geom.Line2D.Double(cx + 0.5, cy - r + 0.5, cx + 0.5, cy + r + 0.5));
					break;
				case MINUS:
					g2.draw(new java.awt.geom.Line2D.Double(cx - r, cy + 0.5, cx + r, cy + 0.5));
					break;
				default:
					break;
				}
			} finally {
				g2.dispose();
			}
		}
	}

	/** Rounded background for a {@link Chip}, with hover and pressed shading. */
	private static void paintChip(Graphics g, javax.swing.AbstractButton b, boolean hovered) {
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			Color base = b.getBackground();
			if (b.isEnabled()) {
				if (b.getModel().isPressed()) {
					base = shade(base, -0.12);
				} else if (hovered) {
					base = shade(base, 0.14);
				}
			}
			g2.setColor(base);
			g2.fillRoundRect(0, 0, b.getWidth(), b.getHeight(), CHIP_ARC, CHIP_ARC);
		} finally {
			g2.dispose();
		}
	}

	/**
	 * Moves a colour toward white (positive amount) or black (negative).
	 * Used instead of {@link Color#brighter()}/{@code darker()}, which are
	 * multiplicative and so do nothing at all to pure black and blow out
	 * already-light colours.
	 */
	private static Color shade(Color c, double amount) {
		double target = amount >= 0 ? 255 : 0;
		double f = Math.abs(amount);
		return new Color(
				(int) Math.round(c.getRed() + (target - c.getRed()) * f),
				(int) Math.round(c.getGreen() + (target - c.getGreen()) * f),
				(int) Math.round(c.getBlue() + (target - c.getBlue()) * f));
	}

	private Color toolbarBg() {
		return this.timePanel.isDarkMode() ? TOOLBAR_BG_DARK : TOOLBAR_BG_LIGHT;
	}

	private Color buttonOffBg() {
		return this.timePanel.isDarkMode() ? BUTTON_OFF_BG_DARK : BUTTON_OFF_BG_LIGHT;
	}

	private Color buttonText() {
		return this.timePanel.isDarkMode() ? BUTTON_TEXT_DARK : BUTTON_TEXT_LIGHT;
	}

	/**
	 * A toolbar that never hides its own buttons.
	 *
	 * <p>The original was a single {@link FlowLayout} row in a panel pinned
	 * to a fixed 52px height. FlowLayout wraps when it runs out of width but
	 * the fixed height did not grow with it, so on a narrow window the
	 * wrapped row was drawn underneath the plot - the controls were still
	 * there, just invisible and unreachable. Here the height is derived from
	 * the width and reported through {@link #getPreferredSize()}, which
	 * BorderLayout.NORTH honours.
	 *
	 * <p>Every measurement below is deliberately side-effect free. An earlier
	 * version measured a group by calling {@code setSize} on it first and
	 * reading back its preferred size; since Swing calls
	 * {@code getPreferredSize()} whenever it likes, that quietly resized the
	 * two groups mid-layout and left their buttons positioned for a width
	 * they no longer had - they ended up laid out off the right-hand edge of
	 * the window. Measure without touching anything.
	 */
	private final class Toolbar extends JPanel {

		private static final long serialVersionUID = 1L;

		private Toolbar() {
			super(null);
		}

		/**
		 * BorderLayout.NORTH honours this, which is what guarantees the bar
		 * is never overlapped: the height reported is the height the buttons
		 * actually occupy at the current width, wrapping included.
		 */
		@Override
		public Dimension getPreferredSize() {
			int width = this.layoutWidth();
			return new Dimension(width, this.heightFor(width));
		}

		/** The width to lay out against, before this bar has ever been sized. */
		private int layoutWidth() {
			int width = this.getWidth();
			if (width <= 0 && this.getParent() != null) {
				width = this.getParent().getWidth();
			}
			return width > 0 ? width : JE802Gui.this.theGuiWidth;
		}

		/** True when both groups fit side by side on one row at this width. */
		private boolean fitsOneRow(int width) {
			return rowWidth(JE802Gui.this.toolbarLeft) + rowWidth(JE802Gui.this.toolbarRight)
					+ TOOLBAR_GROUP_GAP <= width;
		}

		/** The height this bar needs at the given width, margin included. */
		int heightFor(int width) {
			int left = wrappedHeight(JE802Gui.this.toolbarLeft, width);
			int right = wrappedHeight(JE802Gui.this.toolbarRight, width);
			int rows = this.fitsOneRow(width) ? Math.max(left, right) : left + right;
			return rows + TOOLBAR_BOTTOM_MARGIN;
		}

		@Override
		public void doLayout() {
			int width = this.getWidth();
			JPanel left = JE802Gui.this.toolbarLeft;
			JPanel right = JE802Gui.this.toolbarRight;
			if (this.fitsOneRow(width)) {
				int lw = rowWidth(left);
				int rw = rowWidth(right);
				int h = Math.max(wrappedHeight(left, lw), wrappedHeight(right, rw));
				left.setBounds(0, 0, lw, h);
				// Right group is right-aligned, but never allowed to start
				// before the left group ends.
				right.setBounds(Math.max(lw, width - rw), 0, rw, h);
			} else {
				// Too narrow: stack the groups. Each gets the full width and
				// wraps internally, so even at absurd window sizes every
				// button stays on screen.
				int lh = wrappedHeight(left, width);
				int rh = wrappedHeight(right, width);
				left.setBounds(0, 0, width, lh);
				right.setBounds(0, lh, width, rh);
			}
			// The groups were just resized, so their own FlowLayouts have to
			// re-run against the new width. Without this they keep the child
			// positions they computed for the previous one.
			left.doLayout();
			right.doLayout();
		}
	}

	/** Width a group needs to keep all its buttons on one row. Measures only. */
	private static int rowWidth(JPanel group) {
		FlowLayout flow = (FlowLayout) group.getLayout();
		Insets insets = group.getInsets();
		int width = 0;
		for (java.awt.Component c : group.getComponents()) {
			if (!c.isVisible()) {
				continue;
			}
			width += (width == 0 ? 0 : flow.getHgap()) + c.getPreferredSize().width;
		}
		return width + insets.left + insets.right + flow.getHgap() * 2;
	}

	/**
	 * Height a group occupies once its buttons wrap at the given width.
	 * Measures only - see the note on {@link Toolbar} about why that matters.
	 */
	private static int wrappedHeight(JPanel group, int width) {
		FlowLayout flow = (FlowLayout) group.getLayout();
		Insets insets = group.getInsets();
		int available = Math.max(1, width - insets.left - insets.right - flow.getHgap() * 2);
		int rowWidth = 0;
		int rowHeight = 0;
		int total = 0;
		for (java.awt.Component c : group.getComponents()) {
			if (!c.isVisible()) {
				continue;
			}
			Dimension d = c.getPreferredSize();
			if (rowWidth > 0 && rowWidth + flow.getHgap() + d.width > available) {
				total += rowHeight + flow.getVgap();
				rowWidth = 0;
				rowHeight = 0;
			}
			rowWidth += (rowWidth == 0 ? 0 : flow.getHgap()) + d.width;
			rowHeight = Math.max(rowHeight, d.height);
		}
		total += rowHeight;
		return total + insets.top + insets.bottom + flow.getVgap() * 2;
	}

	/**
	 * The window's own title bar, replacing the OS one.
	 *
	 * <p>Windows draws the real title bar itself and Swing has no way to
	 * recolour it, so on a dark timeline the window was capped by a light
	 * grey strip with light grey buttons - the one part of the window that
	 * ignored the theme. Drawing it here is the only way it can follow.
	 */
	private JPanel createTitleBar(String aScenario) {
		JPanel bar = new JPanel(new BorderLayout());
		bar.setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 0));

		// Just the scenario's file name. The full URI is most of a screen
		// wide and the interesting part is at the end of it.
		String name = aScenario == null ? "" : aScenario;
		int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		if (slash >= 0 && slash + 1 < name.length()) {
			name = name.substring(slash + 1);
		}
		this.titleLabel = new JLabel("Jemula802  \u00b7  " + name);
		this.titleLabel.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 12));
		bar.add(this.titleLabel, BorderLayout.WEST);

		JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
		controls.setOpaque(false);
		Font glyphFont = new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 12);

		this.minimiseButton = new GlyphButton(GlyphButton.MINIMISE, 38, 28);
		this.minimiseButton.setToolTipText("Minimise");
		this.minimiseButton.addActionListener(e -> this.setExtendedState(JFrame.ICONIFIED));

		this.maximiseButton = new GlyphButton(GlyphButton.MAXIMISE, 38, 28);
		this.maximiseButton.setToolTipText("Maximise / restore");
		this.maximiseButton.addActionListener(e -> this.toggleMaximised());

		this.closeButton = new GlyphButton(GlyphButton.CLOSE, 38, 28);
		this.closeButton.setToolTipText("Close");
		// Dispatched as a window event rather than dispose()d directly, so
		// the windowClosing handler still runs (it stops the polling timer)
		// and the frame's close operation still applies.
		this.closeButton.addActionListener(
				e -> this.dispatchEvent(new WindowEvent(this, WindowEvent.WINDOW_CLOSING)));

		for (JButton b : new JButton[] { this.minimiseButton, this.maximiseButton, this.closeButton }) {
			this.styleButton(b, glyphFont, 12);
			// styleButton's padding is sized for text; these draw their own
			// glyph inside a fixed box, so drop it and keep the box.
			b.setBorder(BorderFactory.createEmptyBorder());
			controls.add(b);
		}
		bar.add(controls, BorderLayout.EAST);

		// Drag anywhere on the bar to move the window; double-click to
		// maximise, both of which the OS bar used to provide for free.
		MouseAdapter drag = new MouseAdapter() {
			private Point grabScreen;
			private Point grabWindow;

			@Override
			public void mousePressed(MouseEvent e) {
				this.grabScreen = e.getLocationOnScreen();
				this.grabWindow = JE802Gui.this.getLocation();
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				if (this.grabScreen == null || JE802Gui.this.isMaximised()) {
					return;
				}
				Point now = e.getLocationOnScreen();
				JE802Gui.this.setLocation(this.grabWindow.x + now.x - this.grabScreen.x,
						this.grabWindow.y + now.y - this.grabScreen.y);
			}

			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() == 2) {
					JE802Gui.this.toggleMaximised();
				}
			}
		};
		bar.addMouseListener(drag);
		bar.addMouseMotionListener(drag);
		return bar;
	}

	private boolean isMaximised() {
		return (this.getExtendedState() & JFrame.MAXIMIZED_BOTH) == JFrame.MAXIMIZED_BOTH;
	}

	private void toggleMaximised() {
		this.setExtendedState(this.isMaximised() ? JFrame.NORMAL : JFrame.MAXIMIZED_BOTH);
		// The maximise glyph shows maximise-vs-restore, so it has to be
		// repainted when that changes - nothing else would trigger it.
		this.maximiseButton.repaint();
	}

	/**
	 * Edge-dragging to resize, which an undecorated window otherwise loses
	 * entirely. Listens on the shell panel: its border leaves a few pixels
	 * around the edge covered by no child, so those pixels are where these
	 * events arrive.
	 */
	private void installResizeSupport(JPanel shell) {
		MouseAdapter resize = new MouseAdapter() {
			private int zone;
			private Point grabScreen;
			private Rectangle grabBounds;

			private int zoneAt(Point p, int w, int h) {
				int z = 0;
				if (p.y <= RESIZE_EDGE) {
					z |= ZONE_NORTH;
				} else if (p.y >= h - RESIZE_EDGE) {
					z |= ZONE_SOUTH;
				}
				if (p.x <= RESIZE_EDGE) {
					z |= ZONE_WEST;
				} else if (p.x >= w - RESIZE_EDGE) {
					z |= ZONE_EAST;
				}
				return z;
			}

			private Cursor cursorFor(int z) {
				switch (z) {
				case ZONE_NORTH:
					return Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR);
				case ZONE_SOUTH:
					return Cursor.getPredefinedCursor(Cursor.S_RESIZE_CURSOR);
				case ZONE_WEST:
					return Cursor.getPredefinedCursor(Cursor.W_RESIZE_CURSOR);
				case ZONE_EAST:
					return Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR);
				case ZONE_NORTH | ZONE_WEST:
					return Cursor.getPredefinedCursor(Cursor.NW_RESIZE_CURSOR);
				case ZONE_NORTH | ZONE_EAST:
					return Cursor.getPredefinedCursor(Cursor.NE_RESIZE_CURSOR);
				case ZONE_SOUTH | ZONE_WEST:
					return Cursor.getPredefinedCursor(Cursor.SW_RESIZE_CURSOR);
				case ZONE_SOUTH | ZONE_EAST:
					return Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR);
				default:
					return Cursor.getDefaultCursor();
				}
			}

			@Override
			public void mouseMoved(MouseEvent e) {
				if (JE802Gui.this.isMaximised()) {
					shell.setCursor(Cursor.getDefaultCursor());
					return;
				}
				shell.setCursor(this.cursorFor(this.zoneAt(e.getPoint(), shell.getWidth(), shell.getHeight())));
			}

			@Override
			public void mousePressed(MouseEvent e) {
				this.zone = JE802Gui.this.isMaximised() ? 0
						: this.zoneAt(e.getPoint(), shell.getWidth(), shell.getHeight());
				this.grabScreen = e.getLocationOnScreen();
				this.grabBounds = JE802Gui.this.getBounds();
			}

			@Override
			public void mouseReleased(MouseEvent e) {
				this.zone = 0;
				shell.setCursor(Cursor.getDefaultCursor());
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				if (this.zone == 0 || this.grabScreen == null) {
					return;
				}
				Point now = e.getLocationOnScreen();
				int dx = now.x - this.grabScreen.x;
				int dy = now.y - this.grabScreen.y;
				Rectangle b = new Rectangle(this.grabBounds);
				Dimension min = JE802Gui.this.getMinimumSize();
				if ((this.zone & ZONE_EAST) != 0) {
					b.width = Math.max(min.width, this.grabBounds.width + dx);
				}
				if ((this.zone & ZONE_SOUTH) != 0) {
					b.height = Math.max(min.height, this.grabBounds.height + dy);
				}
				if ((this.zone & ZONE_WEST) != 0) {
					// Dragging the left edge moves the origin as well as the
					// width, and must stop moving it once the width clamps -
					// otherwise the window slides sideways at minimum size.
					b.width = Math.max(min.width, this.grabBounds.width - dx);
					b.x = this.grabBounds.x + this.grabBounds.width - b.width;
				}
				if ((this.zone & ZONE_NORTH) != 0) {
					b.height = Math.max(min.height, this.grabBounds.height - dy);
					b.y = this.grabBounds.y + this.grabBounds.height - b.height;
				}
				JE802Gui.this.setBounds(b);
				JE802Gui.this.validate();
			}
		};
		shell.addMouseListener(resize);
		shell.addMouseMotionListener(resize);
	}

	private JPanel createToolbar() {
		Toolbar bar = new Toolbar();
		bar.setBackground(this.toolbarBg());

		// Left: what is drawn. Right: how it looks, plus help.
		this.toolbarLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 6));
		this.toolbarRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 6));
		this.toolbarLeft.setOpaque(false);
		this.toolbarRight.setOpaque(false);

		// Tooltips throughout: the toolbar labels name the keyboard shortcut
		// but not what the control actually shows, and a student meeting this
		// timeline for the first time has no other way to find out.
		this.backoffButton = new ChipToggleButton("Backoff");
		this.backoffButton.setToolTipText("Show each station's backoff countdown - the blue bar is the "
				+ "full contention window, the lighter part is how much has elapsed.");
		this.backoffButton.addActionListener(e -> this.timePanel.toggleBackoffsWanted());

		this.navButton = new ChipToggleButton("NAV");
		// Tooltip is set in refreshToolbar() instead, which has to vary it by
		// whether the run produced any NAVs at all - setting it here too would
		// just be a dead assignment overwritten on the first refresh.
		this.navButton.addActionListener(e -> this.timePanel.toggleNavsWanted());

		this.channelButton = new ChipButton();
		this.channelButton.setToolTipText("Show only one radio channel at a time, or all of them. Alt+mouse wheel does the same.");
		this.channelButton.addActionListener(e -> this.timePanel.cycleChannel());

		this.frameButton = new ChipButton();
		this.frameButton.setToolTipText("Switch frames between filled and outline.");
		this.frameButton.addActionListener(e -> this.timePanel.cycleFrameDrawingState());

		this.themeButton = new ChipToggleButton(null);
		this.themeButton.setToolTipText("Switch the timeline between the dark and light colour schemes.");
		this.themeButton.addActionListener(e -> this.timePanel.toggleDarkMode());

		// The navigation hints used to run along the bottom of the window as a
		// permanent strip of text. They are read once and then never again, so
		// they now live behind this button instead of occupying a row forever.
		this.infoButton = new ChipButton();
		this.infoButton.setText("?");
		this.infoButton.setToolTipText("How to navigate the timeline.");
		this.infoButton.addActionListener(e -> this.showNavigationHelp());

		// Zoom was reachable only by keyboard (I/O/+/-) with nothing on
		// screen to reveal it. Added alongside the shortcuts, never
		// replacing them (GUIDE.md rule 5).
		this.zoomInButton = new GlyphButton(GlyphButton.PLUS, 32, 30);
		this.zoomInButton.setToolTipText("Zoom in (I or +). Ctrl+mouse wheel zooms around the pointer instead.");
		this.zoomInButton.addActionListener(e -> this.zoomBy(true));
		this.zoomOutButton = new GlyphButton(GlyphButton.MINUS, 32, 30);
		this.zoomOutButton.setToolTipText("Zoom out (O or \u2212).");
		this.zoomOutButton.addActionListener(e -> this.zoomBy(false));

		Font buttonFont = new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 13);
		for (javax.swing.AbstractButton b : new javax.swing.AbstractButton[] {
				this.backoffButton, this.navButton, this.channelButton }) {
			this.styleButton(b, buttonFont, 18);
			this.toolbarLeft.add(b);
		}
		for (javax.swing.AbstractButton b : new javax.swing.AbstractButton[] {
				this.frameButton, this.themeButton }) {
			this.styleButton(b, buttonFont, 18);
			this.toolbarRight.add(b);
		}
		// Square-ish, so it reads as an icon next to the two word-labelled
		// buttons rather than a third option.
		this.styleButton(this.infoButton, buttonFont, 12);
		this.toolbarRight.add(this.infoButton);

		bar.add(this.toolbarLeft);
		bar.add(this.toolbarRight);
		return bar;
	}

	/**
	 * Zoom and pan shortcuts, bound on the root pane.
	 *
	 * <p>{@code WHEN_IN_FOCUSED_WINDOW} rather than a {@link java.awt.event.KeyListener}:
	 * a listener only fires for the component that holds focus, and in a
	 * window with a scrollbar and a dozen buttons that is rarely the
	 * timeline. That is why the old shortcuts had stopped responding.
	 * Bindings on the root pane fire whenever this window is focused, no
	 * matter which part of it the user last clicked.
	 */
	private void installKeyBindings() {
		JComponent root = this.getRootPane();
		InputMap keys = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
		ActionMap actions = root.getActionMap();

		// Both the main-row and numeric-keypad forms, and VK_EQUALS because
		// that is physically the "+" key on most layouts without Shift.
		for (KeyStroke k : new KeyStroke[] {
				KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_I, 0),
				KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_PLUS, 0),
				KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ADD, 0),
				KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_EQUALS, 0) }) {
			keys.put(k, "zoomIn");
		}
		for (KeyStroke k : new KeyStroke[] {
				KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_O, 0),
				KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_MINUS, 0),
				KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_SUBTRACT, 0) }) {
			keys.put(k, "zoomOut");
		}
		keys.put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_LEFT, 0), "panLeft");
		keys.put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_RIGHT, 0), "panRight");

		actions.put("zoomIn", new AbstractAction() {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				JE802Gui.this.zoomBy(true);
			}
		});
		actions.put("zoomOut", new AbstractAction() {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				JE802Gui.this.zoomBy(false);
			}
		});
		actions.put("panLeft", new AbstractAction() {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				JE802Gui.this.panBy(-JE802GuiTimePanel.KEYBOARD_PAN_PIXELS);
			}
		});
		actions.put("panRight", new AbstractAction() {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(java.awt.event.ActionEvent e) {
				JE802Gui.this.panBy(JE802GuiTimePanel.KEYBOARD_PAN_PIXELS);
			}
		});
	}

	/** One zoom step about the centre of the view, shared by key and button. */
	private void zoomBy(boolean in) {
		if (in) {
			this.timePanel.getGuiContext().zoomInAboutCentre(this.timePanel.getWidth());
		} else {
			this.timePanel.getGuiContext().zoomOutAboutCentre(this.timePanel.getWidth());
		}
		this.timePanel.repaint();
		this.refreshZoomLabel();
	}

	/** One pan step, shared by the arrow keys. */
	private void panBy(double pixels) {
		this.timePanel.getGuiContext().panByPixels(pixels);
		this.timePanel.clampPanelMinTimeAndRepaint();
		this.refreshZoomLabel();
	}

	/** Shared button chrome: flat, non-focusable, themed. */
	private void styleButton(javax.swing.AbstractButton b, Font font, int hPad) {
		// Non-focusable is load-bearing, not cosmetic: a focused button steals
		// key events from the timeline and every keyboard shortcut dies from
		// the first click onwards.
		b.setFocusable(false);
		b.setHorizontalTextPosition(SwingConstants.CENTER);
		b.setFont(font);
		b.setForeground(this.buttonText());
		// The chip paints its own rounded background, so every piece of
		// stock button chrome underneath has to be switched off - otherwise
		// the platform's square bevel draws over the rounded corners.
		b.setOpaque(false);
		b.setContentAreaFilled(false);
		b.setBorderPainted(false);
		b.setFocusPainted(false);
		b.setBorder(BorderFactory.createEmptyBorder(10, hPad, 10, hPad));
		b.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
		if (b instanceof Chip) {
			b.addMouseListener(new MouseAdapter() {
				@Override
				public void mouseEntered(MouseEvent e) {
					((Chip) b).setHovered(true);
					b.repaint();
				}

				@Override
				public void mouseExited(MouseEvent e) {
					((Chip) b).setHovered(false);
					b.repaint();
				}
			});
		}
	}

	/**
	 * Builds the floating zoom control that sits on top of the plot: zoom
	 * out, the current zoom and visible time window, zoom in.
	 */
	private JPanel createZoomOverlay() {
		JPanel overlay = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 5)) {
			private static final long serialVersionUID = 1L;

			@Override
			protected void paintComponent(Graphics g) {
				// Rounded card rather than a hard rectangle: this floats on
				// the canvas, and a square panel dropped on the plot reads as
				// a rendering glitch rather than a control.
				Graphics2D g2 = (Graphics2D) g.create();
				try {
					g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
					g2.setColor(this.getBackground());
					g2.fillRoundRect(0, 0, this.getWidth(), this.getHeight(), CHIP_ARC, CHIP_ARC);
					g2.setColor(shade(this.getBackground(), JE802Gui.this.timePanel.isDarkMode() ? 0.18 : -0.12));
					g2.drawRoundRect(0, 0, this.getWidth() - 1, this.getHeight() - 1, CHIP_ARC, CHIP_ARC);
				} finally {
					g2.dispose();
				}
			}
		};
		overlay.setOpaque(false);
		// Styled here rather than in createToolbar's loop because these two
		// no longer live on the toolbar. The setFocusable(false) inside
		// styleButton is the part that matters: these sit on top of the
		// timeline, so they are the buttons a user is most likely to click,
		// and a focused button swallows the key events the timeline needs.
		Font zoomFont = new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 14);
		for (JButton b : new JButton[] { this.zoomOutButton, this.zoomInButton }) {
			this.styleButton(b, zoomFont, 10);
			b.setBorder(BorderFactory.createEmptyBorder());
		}
		this.zoomLabel = new JLabel("100%");
		this.zoomLabel.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 12));
		this.zoomLabel.setHorizontalAlignment(SwingConstants.CENTER);
		// Fixed width, and this is load-bearing rather than cosmetic. The
		// readout's text changes constantly while panning and zooming ("99%"
		// vs "1440%", "0.0 - 40.0 ms" vs "10.2 - 88.0 ms"), so its preferred
		// width changed with it - but the overlay's bounds were only
		// recomputed on a resize. Once the content wanted more room than the
		// bounds allowed, FlowLayout pushed the "+" onto a second row that
		// was clipped, and the button simply vanished depending on where you
		// had scrolled to. A stable width means the overlay never needs to
		// grow, and also stops it twitching sideways as the digits change.
		this.zoomLabel.setPreferredSize(new Dimension(116, 32));
		overlay.add(this.zoomOutButton);
		overlay.add(this.zoomLabel);
		overlay.add(this.zoomInButton);
		return overlay;
	}

	/**
	 * The navigation hints, on demand - see {@link #infoButton}.
	 *
	 * <p>Undecorated with a header drawn here rather than a stock
	 * {@code JOptionPane}. Swing cannot recolour a native title bar, so a
	 * normal dialog opens with an OS-coloured strip above a themed body -
	 * light chrome around dark content, which looks like a bug. Owning the
	 * whole surface is the only way it follows the timeline's theme.
	 */
	private void showNavigationHelp() {
		boolean dark = this.timePanel.isDarkMode();
		Color bg = this.toolbarBg();
		Color fg = this.buttonText();

		// Not modal. Undecorated and modal together is a trap: if anything
		// goes wrong with the one close affordance there is no way out of
		// the window at all, which is exactly what happened when the close
		// button was a font glyph that would not render.
		JDialog dialog = new JDialog(this, false);
		dialog.setUndecorated(true);

		JPanel root = new JPanel(new BorderLayout());
		root.setBackground(bg);
		root.setBorder(BorderFactory.createLineBorder(shade(bg, dark ? 0.22 : -0.16), 1));

		JPanel header = new JPanel(new BorderLayout());
		header.setBackground(BUTTON_ON_BG);
		header.setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 12));
		JLabel title = new JLabel("Navigating the timeline");
		title.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 14));
		title.setForeground(Color.WHITE);
		header.add(title, BorderLayout.WEST);

		// Same drawn cross as the window's own close button. It was a
		// "\u2715" character before, which this font does not have - it
		// rendered as a tofu box, so there was nothing recognisable to aim
		// at even though the button itself was there.
		GlyphButton close = new GlyphButton(GlyphButton.CLOSE, 34, 26);
		this.styleButton(close, new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 13), 10);
		close.setBorder(BorderFactory.createEmptyBorder());
		close.setBackground(BUTTON_ON_BG);
		close.setForeground(Color.WHITE);
		close.addActionListener(e -> dialog.dispose());
		header.add(close, BorderLayout.EAST);

		JLabel body = new JLabel("<html><div style='width:360px'>"
				+ helpRow(fg, "Pan", "Drag the timeline, scroll the wheel, press the left and right arrow "
						+ "keys, or use the bar below the plot.")
				+ helpRow(fg, "Zoom", "+ and \u2212 on the plot, the I and O keys, or Ctrl+wheel to zoom at the "
						+ "pointer. Left-click zooms in, right-click zooms out.")
				+ helpRow(fg, "Show and hide", "Use the toolbar buttons. Alt+wheel also steps through the "
						+ "radio channels.")
				+ "</div></html>");
		body.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.PLAIN, 12));
		body.setForeground(fg);
		body.setBorder(BorderFactory.createEmptyBorder(16, 18, 18, 18));

		root.add(header, BorderLayout.NORTH);
		root.add(body, BorderLayout.CENTER);
		dialog.setContentPane(root);

		// Escape closes it. Without decorations there is no window-manager
		// close affordance beyond the button above, and a modal dialog with
		// no way out on the keyboard is a trap.
		root.registerKeyboardAction(e -> dialog.dispose(),
				KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		// Third way out, because this window has no OS chrome to fall back
		// on: clicking the text dismisses it too.
		body.addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				dialog.dispose();
			}
		});

		dialog.pack();
		dialog.setLocationRelativeTo(this);
		dialog.setVisible(true);
	}

	/** One labelled block of help text, coloured for the current theme. */
	private static String helpRow(Color fg, String heading, String detail) {
		String muted = String.format("#%02x%02x%02x",
				shade(fg, -0.25).getRed(), shade(fg, -0.25).getGreen(), shade(fg, -0.25).getBlue());
		return "<p style='margin:0 0 10px 0'><b>" + heading + "</b><br>"
				+ "<span style='color:" + muted + "'>" + detail + "</span></p>";
	}

	/**
	 * Pins the floating zoom control to the bottom-right of the plot.
	 *
	 * <p>Bottom, not top: the time-axis labels (10ms, 20ms, ...) run along
	 * the top of the canvas and the overlay would sit on them. Coordinates
	 * are converted into the layered pane's space because that is the
	 * overlay's parent now, not the content pane.
	 */
	private void positionZoomOverlay() {
		if (this.zoomOverlay == null || this.jScrollPaneTime == null) {
			return;
		}
		java.awt.Rectangle plot = javax.swing.SwingUtilities.convertRectangle(
				this.jScrollPaneTime.getParent(), this.jScrollPaneTime.getBounds(), this.getLayeredPane());
		Dimension size = this.zoomOverlay.getPreferredSize();
		if (plot.width <= 0 || plot.height <= 0) {
			return;
		}
		int x = plot.x + Math.max(0, plot.width - size.width - PLOT_OVERLAY_MARGIN);
		int y = plot.y + Math.max(0, plot.height - size.height - PLOT_OVERLAY_MARGIN);
		this.zoomOverlay.setBounds(x, y, size.width, size.height);
		this.zoomOverlay.revalidate();
		this.zoomOverlay.repaint();
	}

	/** Syncs the toolbar buttons' selected/label/theme state from the timeline panel - called after any toggle, from either the keyboard or a button click (including the theme toggle itself). */
	private void refreshToolbar() {
		Color offBg = this.buttonOffBg();
		Color text = this.buttonText();
		this.toolbar.setBackground(this.toolbarBg());
		this.backoffButton.setSelected(this.timePanel.isBackoffsWanted());
		this.backoffButton.setBackground(this.timePanel.isBackoffsWanted() ? BUTTON_ON_BG : offBg);
		this.backoffButton.setForeground(text);
		// A scenario can legitimately produce zero NAV periods - virtual
		// carrier sense needs a station that overhears a frame addressed to
		// someone else, which never happens with two stations running one
		// access category each. Leaving the button live in that case makes
		// "hidden" and "does not exist" look identical, so pressing it reads
		// as a broken toggle. Disabled + a one-word label says which it is.
		boolean hasNavs = this.timePanel.hasNavs();
		boolean navsShown = hasNavs && this.timePanel.isNavsWanted();
		this.navButton.setEnabled(hasNavs);
		this.navButton.setText(hasNavs ? "NAV" : "NAV: none");
		this.navButton.setToolTipText(hasNavs
				? "Show NAV (network allocation vector) periods - how long a station defers because another station's frame reserved the medium."
				: "This scenario produced no NAV periods: no station ever overhears a frame addressed to someone else.");
		this.navButton.setSelected(navsShown);
		this.navButton.setBackground(navsShown ? BUTTON_ON_BG : offBg);
		// Swing does not repaint a disabled foreground for us here: these
		// buttons are setOpaque(true)/setBorderPainted(false), so the greying
		// that normally signals "disabled" has to be applied explicitly.
		this.navButton.setForeground(hasNavs ? text : BUTTON_DISABLED_TEXT);
		boolean framesFilled = this.timePanel.getFrameDrawingState() == 0;
		this.frameButton.setText(framesFilled ? "Frames: filled" : "Frames: outline");
		// Blue only while the frames are actually filled, exactly like the
		// channel button next to it: blue for a specific choice, plain for
		// the neutral one. Full text colour in both states - the greyed-out
		// treatment belongs to the NAV button, which really is unusable when
		// a scenario produced no NAVs. Greying a live control instead says
		// "you cannot press this", which is untrue here.
		this.frameButton.setBackground(framesFilled ? BUTTON_ON_BG : offBg);
		this.frameButton.setForeground(text);
		int channel = this.timePanel.getCurrentChannel();
		this.channelButton.setText(channel == 0 ? "Channel: all" : "Channel: " + channel);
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
		this.infoButton.setBackground(offBg);
		this.infoButton.setForeground(text);
		if (this.titleBar != null) {
			// The whole point of owning the title bar: it changes with the
			// theme like the rest of the window.
			Color titleBg = shade(this.toolbarBg(), this.timePanel.isDarkMode() ? -0.35 : -0.05);
			this.titleBar.setBackground(titleBg);
			this.titleLabel.setForeground(shade(text, this.timePanel.isDarkMode() ? -0.25 : 0.0));
			for (JButton b : new JButton[] { this.minimiseButton, this.maximiseButton, this.closeButton }) {
				b.setBackground(titleBg);
				b.setForeground(text);
			}
			this.titleBar.repaint();
			if (this.shellPanel != null) {
				this.shellPanel.setBackground(titleBg);
			}
		}
		if (this.chromePanel != null) {
			this.chromePanel.setBackground(this.toolbarBg());
		}
		this.getContentPane().setBackground(this.toolbarBg());
		if (this.zoomOverlay != null) {
			// The overlay sits on the canvas, so it takes the toolbar's
			// colour to stay legible against either theme's plot background.
			this.zoomOverlay.setBackground(this.toolbarBg());
			this.zoomLabel.setForeground(text);
			this.zoomOverlay.repaint();
		}
		this.applyScrollBarTheme();
		// Two of these buttons are built with no text and only get their
		// labels here, so their widths just changed. Without a revalidate
		// the toolbar keeps the sizes it measured when they were empty and
		// the right-hand group sits off the edge of the window.
		this.toolbar.revalidate();
		this.toolbar.repaint();
		this.positionZoomOverlay();
	}

	/**
	 * Updates the floating zoom readout from the timeline's current pan/zoom
	 * state. Called on a timer - see the constructor.
	 *
	 * <p>Shows zoom as a percentage of the zoom the window opened at, with
	 * the visible time window underneath. "px/ms", which the old status bar
	 * printed, is a unit internal to the renderer - it tells a reader
	 * nothing about how far in they are.
	 */
	private void refreshZoomLabel() {
		if (this.zoomLabel == null) {
			return;
		}
		JE802GuiContext ctx = this.timePanel.getGuiContext();
		if (ctx.thePanel_min_ms == null || ctx.thePanel_max_ms == null) {
			return;
		}
		this.zoomLabel.setText(String.format(
				"<html><div style='text-align:center'>%s<br>%s – %s ms</div></html>",
				formatZoom(ctx.zoomPercent()), formatMs(ctx.thePanel_min_ms), formatMs(ctx.thePanel_max_ms)));
		// The card is non-opaque and floats over a canvas that repaints
		// underneath it, so repaint the whole thing rather than letting
		// Swing repaint only the label's own rectangle - that is what left
		// half-drawn buttons behind.
		this.zoomOverlay.repaint();
	}

	/**
	 * Zoom percentages span a huge range here (the zoom clamps are 1e-8 and
	 * 1e5 px/ms), so a fixed number of decimals is either noise at one end
	 * or a useless "0%" at the other.
	 */
	private static String formatZoom(double percent) {
		if (percent >= 100) {
			return String.format("%.0f%%", percent);
		}
		if (percent >= 10) {
			return String.format("%.1f%%", percent);
		}
		return String.format("%.2f%%", percent);
	}

	/** Whole milliseconds once the window is wide, finer when zoomed right in. */
	private static String formatMs(double ms) {
		if (Math.abs(ms) >= 100) {
			return String.format("%.0f", ms);
		}
		return String.format("%.1f", ms);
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
