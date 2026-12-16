package gui;

import kernel.JETime;

/** Optional observation of receiver-filtered packet energy. It cannot change reception decisions. */
public interface JE802SpectrumSink {
    void addSpectrumSignal(JETime start, JETime duration, int receiver, int channel,
            int source, String type, long sequence, double powerMw, double noiseMw,
            double centerMhz, double bandwidthMhz);
}
