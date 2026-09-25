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

package layer1_802Phy;

import kernel.JEmula;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * @author Stefan Mangold
 * 
 */
public class JE802PhyMode extends JEmula {

	private String theName;

	private int theRate_Mbps;

	private int theBitPerSymbol;

	private int theId;

	// Index i holds the bit error probability at i dB SNIR (as parsed from
	// the scenario's comma-separated `bitErrorProbabilitiesPerDb` attribute,
	// whose values are already implicitly indexed by position). This used
	// to be a Map<Integer,Double>, boxing and hashing an int lookup that
	// happens once per receiver per transmission in the medium's hottest
	// method (JEWirelessMedium.transmitStart/transmitEnd) - a plain array
	// removes both. MISSING_PROBABILITY stands in for "no entry", chosen so
	// it also satisfies the same "<= 0 -> zero error probability" branch a
	// real 0.0 entry would in getPacketErrorProb, preserving the original
	// null-or-zero behavior exactly.
	private double[] bitErrorProbabilities = new double[0];

	private static final double MISSING_PROBABILITY = -1.0;

	private boolean basic;

	/**
	 * 
	 * @param aPhyModeNode
	 */
	public JE802PhyMode(final Node aPhyModeNode) {
		Element phyModeNode = (Element) aPhyModeNode;

		if (phyModeNode.getNodeName().equals("aPhyMode")) {
			this.message("XML definition " + phyModeNode.getNodeName() + " found.", 1);
			this.theName = phyModeNode.getAttribute("Name");
			this.theRate_Mbps = Integer.valueOf(phyModeNode.getAttribute("Mbps"));
			this.theBitPerSymbol = Integer.valueOf(phyModeNode.getAttribute("bit_per_symbol"));
			this.theId = Integer.valueOf(phyModeNode.getAttribute("id"));
			this.basic = Boolean.valueOf(phyModeNode.getAttribute("basic"));
			String bitErrorStr = phyModeNode.getAttribute("bitErrorProbabilitiesPerDb");
			if (!bitErrorStr.isEmpty()) {
				String[] bitErrorsDb = bitErrorStr.split(",");
				this.bitErrorProbabilities = new double[bitErrorsDb.length];
				for (int i = 0; i < bitErrorsDb.length; i++) {
					this.bitErrorProbabilities[i] = Double.parseDouble(bitErrorsDb[i]);
				}
			} else {
				this.warning("Missing xml attribute bitErrorProbabilitiesPerDb.");
			}
		} else {
			error("aPhyMode not found in " + phyModeNode.getNodeName() + " !!!");
		}
	}

	public JE802PhyMode(final JE802PhyMode aPhyMode) {
		this.theName = aPhyMode.getName();
		this.theRate_Mbps = aPhyMode.getRateMbps();
		this.theBitPerSymbol = aPhyMode.getBitsPerSymbol();
		this.theId = aPhyMode.getModeId();
		this.basic = aPhyMode.isBasic();
		this.bitErrorProbabilities = aPhyMode.bitErrorProbabilities.clone();
	}

	@Override
	public void display_status() {
		System.out.println("=========== JEmula object (" + this.getClass() + ") ==========");
		System.out.println("  - name:           " + this.theName);
		System.out.println("  - rate [Mb/s]:    " + this.theRate_Mbps);
		System.out.println("  - bit per symbol: " + this.theBitPerSymbol);
		System.out.println("  - id:             " + this.theId);
		System.out.println("  - basic phy mode: " + this.basic);
		super.display_status();
		System.out.println("=======================================================");
	}

	@Override
	public String toString() {
		return this.theRate_Mbps + "Mb/s";
	}

	public double getPacketErrorProb(int length, double SNIR) {
		if (SNIR < 0) {
			return 1.0;
		}
		int index = (int) SNIR;
		double bitErrorProb = (index >= 0 && index < bitErrorProbabilities.length)
				? bitErrorProbabilities[index] : MISSING_PROBABILITY;
		double packetErrorProb;
		if (bitErrorProb <= 0) { // covers both "no entry at this index" and a genuine 0.0 entry
			packetErrorProb = 0.0;
		} else if (bitErrorProb >= 1) {
			packetErrorProb = 1.0;
		} else {
			packetErrorProb = 1 - Math.pow(1 - bitErrorProb, 8 * length);
		}
		return packetErrorProb;
	}

	public String getName() {
		return this.theName;
	}

	public int getBitsPerSymbol() {
		return this.theBitPerSymbol;
	}

	public boolean isBasic() {
		return this.basic;
	}

	public int getModeId() {
		return this.theId;
	}

	public int getRateMbps() {
		return this.theRate_Mbps;
	}
}
