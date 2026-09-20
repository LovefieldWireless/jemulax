package layer1_80211Phy;

import layer1_802Phy.JE802Ppdu;
import layer2_80211Mac.JE802_11Mpdu;

/**
 * The 802.11 flavour of {@link layer1_802Phy.JE802Ppdu}: a MAC frame plus
 * the power and channel it was sent with.
 *
 * <p>Exists mainly to narrow {@code getMpdu()} to {@link JE802_11Mpdu}, so
 * the 802.11 PHY can reach the fields it needs - NAV, access category,
 * addresses - without casting at every use.
 */
public class JE802_11Ppdu extends JE802Ppdu {

	public JE802_11Ppdu(JE802_11Mpdu aMpdu, double aTxPower, int aChannel) {
		super(aTxPower, aChannel);
		this.theMpdu = aMpdu;
	}

	/**
	 * Describes this PPDU: how long it occupies the medium, on which channel,
	 * at what power, and what it carries.
	 *
	 * <p>Deliberately says nothing about <em>when</em>. This used to open with
	 * {@code theUniqueEventScheduler.now()} and an "until" derived from it -
	 * but a PPDU is constructed as {@code new JE802_11Ppdu(mpdu, power,
	 * channel)} and never given a scheduler, so that field is always null and
	 * this method threw a {@link NullPointerException} for every PPDU ever
	 * created.
	 *
	 * <p>Latent rather than live: nothing in the simulator prints a PPDU, so
	 * it never fired in a normal run. It fired the moment someone tried to
	 * debug one - which is precisely when a crash in a {@code toString} is
	 * least welcome, and is how it was found here.
	 */
	@Override
	public String toString() {
		return "TX PPDU(duration:" + this.theMpdu.getTxTime() + "/Channel:" + this.theChannelNumber
				+ "/Power:" + this.theTxPower_mW + "/" + this.theMpdu + ")";
	}

	@Override
	public JE802_11Mpdu getMpdu() {
		return (JE802_11Mpdu) theMpdu;
	}

	public void setMpdu(JE802_11Mpdu theMpdu) {
		this.theMpdu = theMpdu;
	}

	@Override
	public JE802_11Ppdu clone() {
		JE802_11Ppdu aCopy = new JE802_11Ppdu(getMpdu(), theTxPower_mW, theChannelNumber);
		aCopy.isJammed = isJammed;
		return aCopy;
	}
}
