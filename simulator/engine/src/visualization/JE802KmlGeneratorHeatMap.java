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

package visualization;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

import javax.imageio.ImageIO;

import kernel.JETime;
import layer0_medium.JEWirelessMedium;
import layer1_802Phy.JE802Phy;


import org.w3c.dom.Document;
import org.w3c.dom.Element;

import station.JE802Station;
import util.Vector3d;

/**
 * KML layer rendering signal coverage as a ground-level heat map.
 *
 * <p>Samples the medium's path loss over a grid of points around the
 * stations and colors each cell by received power, which is what makes
 * coverage holes and interference overlap visible at a glance rather than
 * only as numbers in a CSV.
 *
 * <p>Cost scales with the square of the grid resolution, so this is the most
 * expensive layer to generate; scenarios that do not need it should leave it
 * switched off.
 */
public class JE802KmlGeneratorHeatMap extends JE802KmlGenerator {

  private final double maxTxdBm;

  private final double minTxdBm;

  private final int alpha = 255;

  private final String pathInKmz;

  private final String powerFileName = "power.png";

  private final String channelFileName = "channels.png";

  private final String addressFileName = "addresses.png";

  private final double thePixelLength_m; 	// length (width) of a pixel in the images in meters

  private final JEWirelessMedium theUniqueWirelessMedium;

  private String resultPath;

  public JE802KmlGeneratorHeatMap(final Document doc, final List<JE802Station> stations, final String filename, final double aPixelLength_m, final double maxTxdBm, final double minTxdBm, final JEWirelessMedium aMedium, String path) {
    super(doc, stations);
    this.thePixelLength_m = aPixelLength_m;
    this.pathInKmz = "kml/";
    this.minTxdBm = minTxdBm;
    this.maxTxdBm = maxTxdBm;
    this.theUniqueWirelessMedium = aMedium;
    this.resultPath = path;
  }

  @Override
  public Element createDOM() {
    createGroundHeatmaps();

    Element power = createCoverage(this.powerFileName);
    Element channels = createCoverage(this.channelFileName);
    Element address = createCoverage(this.addressFileName);

    List<Element> aListOfPowerHeatmaps = new ArrayList<>();
    aListOfPowerHeatmaps.add(power);    
    List<Element> aListOfChannelHeatmaps = new ArrayList<>();
    aListOfChannelHeatmaps.add(channels);
    List<Element> aListOfAddressHeatmaps = new ArrayList<>();
    aListOfAddressHeatmaps.add(address);

    Element powerFolder = this.createFolder(aListOfPowerHeatmaps, "Radio Power", true,true);
    Element channelFolder = this.createFolder(aListOfChannelHeatmaps, "Freq Channels", true,false);
    Element addressFolder = this.createFolder(aListOfAddressHeatmaps, "MAC Addresses", true,false);

    List<Element> powerHeatmaps = new ArrayList<>();
    powerHeatmaps.add(powerFolder);
    powerHeatmaps.add(channelFolder);
    powerHeatmaps.add(addressFolder);
    Element aHeatmapFolder = this.createFolder(powerHeatmaps, "Ground Heatmaps (three options)", false,true);

    return aHeatmapFolder;
  }

  /**
   * Creates images for power, channels and MAC addresses This function does
   * all in one because its faster than calculating the power level of a point
   * for each image separately.
   */
  private void createGroundHeatmaps() {
    double bounds[] = getBounds();
    double latMax = bounds[0];
    double latMin = bounds[1];
    double longMax = bounds[2];
    double longMin = bounds[3];

    double latSquareAngle = meters2DegreesLatitude(this.thePixelLength_m);
    double longSquareAngle = meters2DegreesLongitude(this.thePixelLength_m, latMax);
    double latDifference = latMax - latMin;
    double longDifference = longMax - longMin;

    int latPieces = (int) Math.round(latDifference / latSquareAngle);
    int longPieces = (int) Math.round(longDifference / longSquareAngle);

    // One ARGB value per pixel, row by row from north to south.
    int[] powerPixels = new int[longPieces * latPieces];
    int[] channelPixels = new int[longPieces * latPieces];
    int[] addressPixels = new int[longPieces * latPieces];
    int maxAddress = maxMacAddress();

    // What does not depend on the pixel is worked out before the loop: a map can have millions of them.
    int stationCount = this.theStations.size();
    double[] txPower_mW = new double[stationCount];
    double[] noiseLevel_mW = new double[stationCount];
    int[] channelColor = new int[stationCount];
    int[] addressColor = new int[stationCount];
    List<ToDoubleFunction<Vector3d>> pathlossFrom = new ArrayList<>();
    for (int sta_id = 0; sta_id < stationCount; sta_id++) {
      JE802Station aStation = this.theStations.get(sta_id);
      JE802Phy aPhy = aStation.getPhy();
      txPower_mW[sta_id] = aPhy.getCurrentTransmitPower_mW();
      noiseLevel_mW[sta_id] = aPhy.getCurrentChannel().getNoiseLevel_mW();
      channelColor[sta_id] = this.getChannelColor(aPhy.getCurrentChannelId()).getRGB();
      addressColor[sta_id] = this.calculateAddressColor(aStation.getMac().getMacAddress(), maxAddress).getRGB();
      pathlossFrom.add(this.theUniqueWirelessMedium.pathlossFrom(aPhy, aPhy.getCurrentChannel()));
    }
    double[] cosLong = new double[longPieces];
    double[] sinLong = new double[longPieces];
    for (int j = 0; j < longPieces; j++) {
      double eastEdge = longMax - j * longSquareAngle;
      double westEdge = longMax - (j + 1) * longSquareAngle;
      double centerLong = (westEdge + eastEdge) / 2.0;
      cosLong[j] = Math.cos(Math.toRadians(centerLong));
      sinLong[j] = Math.sin(Math.toRadians(centerLong));
    }
    // transparent if received signal power is equal or BELOW noise
    int transparent = new Color(255, true).getRGB();

    for (int i = 0; i < latPieces; i++) {
      double northEdge = latMax - i * latSquareAngle;
      double southEdge = latMax - (i + 1) * latSquareAngle;
      double centerLat = (northEdge + southEdge) / 2.0;
      double toAxis = Vector3d.earthRadius * Math.cos(Math.toRadians(centerLat));
      double z = Vector3d.earthRadius * Math.sin(Math.toRadians(centerLat));
      for (int j = 0; j < longPieces; j++) {
        Vector3d here = new Vector3d(toAxis * cosLong[j], toAxis * sinLong[j], z);

        double aMaxRxPower_mW = Double.NEGATIVE_INFINITY;
        int aDominantStation = -1;
        double powerSum_mW = 0.0;

        for (int sta_id = 0; sta_id < stationCount; sta_id++) {
          double rxPowerFromStation_mW = txPower_mW[sta_id] * pathlossFrom.get(sta_id).applyAsDouble(here);
          powerSum_mW += rxPowerFromStation_mW;
          if (rxPowerFromStation_mW > aMaxRxPower_mW) {
            aMaxRxPower_mW = rxPowerFromStation_mW;
            aDominantStation = sta_id;
          }
        }
        // some heatmap color only if received signal power is ABOVE noise
        boolean isCovered = powerSum_mW > noiseLevel_mW[aDominantStation];
        int pixel = i * longPieces + longPieces - j - 1;
        powerPixels[pixel] = isCovered
            ? this.calculatePowerColor(powerSum_mW, this.minTxdBm, this.maxTxdBm, this.alpha).getRGB() : transparent;
        channelPixels[pixel] = isCovered ? channelColor[aDominantStation] : transparent;
        addressPixels[pixel] = isCovered ? addressColor[aDominantStation] : transparent;
      }
    }
    this.writeImage(powerPixels, longPieces, latPieces, this.powerFileName);
    this.writeImage(channelPixels, longPieces, latPieces, this.channelFileName);
    this.writeImage(addressPixels, longPieces, latPieces, this.addressFileName);
  }

  /**
   * Color gradient is red to yellow to green to cyan to blue to magenta, looks fancy
   * 
   * @param macAddress
   *            MACAddress of current station
   * @param maxAddress
   *            the highest MACaddress of all theStations
   * @return Color of current theStations MACAddress
   */
  private Color calculateAddressColor(final int macAddress, final int maxAddress) {
    double gradient = (double) macAddress / maxAddress;
    Double r = 0.0;
    Double g = 0.0;
    Double b = 0.0;
    if (gradient >= 0) {
      if (gradient < 0.2) {
        r = 255.0;
        g = gradient * 5.0 * 255.0;
      } else if (gradient < 0.4) {
        g = 255.0;
        r = 255.0 - (gradient - 0.2) * 5.0 * 255.0;
      } else if (gradient < 0.6) {
        g = 255.0;
        b = (gradient - 0.4) * 5.0 * 255.0;
      } else if (gradient < 0.8) {
        b = 255.0;
        g = 255.0 - (gradient - 0.6) * 5.0 * 255.0;
      } else if (gradient <= 1) {
        b = 255.0;
        r = (gradient - 0.8) * 5.0 * 255.0;
      }
    }
    return new Color(r.intValue(), g.intValue(), b.intValue(), this.alpha);
  }

  /**
   * Returns color according to currentLevel of power in dBm. Creates a color
   * gradient from blue over green to red (red is highest power)
   */
  private Color calculatePowerColor(final double current_mW, final double mindBm, final double maxdBm, int alphaValue) {
    // http://stackoverflow.com/questions/20792445/calculate-rgb-value-for-a-range-of-values-to-create-heat-map

    if (maxdBm <= mindBm) {
      this.error("maxdBm must be larger than mindBm in calculatePowerColor. Check values in XML scenario file!");
    }

    double current_dBm = 10 * Math.log10(current_mW);
    double ratio = 0.0;
    double b = 0.0;
    double r = 0.0;
    double g = 0.0;

    alphaValue = 150; // slightly transparent
    
    if (current_dBm > mindBm & current_dBm < maxdBm) {
      ratio = 2 * (current_dBm-mindBm) / (maxdBm - mindBm);      
      b = Math.round(Math.min(255, Math.max(0.0, 255*(1 - ratio))));
      r = Math.round(Math.min(255, Math.max(0.0, 255*(ratio - 1))));
      g = Math.round(Math.min(255, Math.max(0.0, 255 - b - r)));
    } else if (current_dBm <= mindBm) {
      // keep it all dark blue
      b=200.0;
 
    } else if (current_dBm >= maxdBm) {
      b = 0.0;
      r = 255.0;
      g = 0.0;
    }
    Color color = new Color((int) r, (int) g, (int) b, alphaValue);
    return color;
  }


  /**
   * Get bounding box of all theStations +- theCoverageRadius_m
   * 
   * @return bounding coordinates for all theStations
   *         {latitudeMaximum,latitudeMinimum
   *         ,longitudeMaximum,longitudeMinimuim}
   */
  private double[] getBounds() {
    Double latMax = Double.NEGATIVE_INFINITY;
    Double latMin = Double.POSITIVE_INFINITY;
    Double longMax = Double.NEGATIVE_INFINITY;
    Double longMin = Double.POSITIVE_INFINITY;
    for (JE802Station station : this.theStations) {
      JETime startTime = station.getStatEval().getEvaluationStarttime();
      double[] position = convertXYZtoLatLonAlt(station.getXLocation(startTime), station.getYLocation(startTime),
          station.getZLocation(startTime));
      double latHigh = position[0] + meters2DegreesLatitude(this.theUniqueWirelessMedium.getCoverageRange_m());
      if (latHigh > latMax) {
        latMax = latHigh;
      }
      double latLow = position[0] - meters2DegreesLatitude(this.theUniqueWirelessMedium.getCoverageRange_m());
      if (latLow < latMin) {
        latMin = latLow;
      }
      double lonHigh = position[1] + meters2DegreesLongitude(this.theUniqueWirelessMedium.getCoverageRange_m(), position[0]);
      if (lonHigh > longMax) {
        longMax = lonHigh;
      }
      double lonLow = position[1] - meters2DegreesLongitude(this.theUniqueWirelessMedium.getCoverageRange_m(), position[0]);
      if (lonLow < longMin) {
        longMin = lonLow;
      }
    }
    double result[] = { latMax, latMin, longMax, longMin };
    return result;
  }

  /**
   * Gets maximum Mac adress of all theStations
   * 
   * @return maximum mac address over all theStations
   */
  private int maxMacAddress() {
    int maxAddress = Integer.MIN_VALUE;
    for (JE802Station station : this.theStations) {
      if (station.getMac().getMacAddress() > maxAddress) {
        maxAddress = station.getMac().getMacAddress();
      }
    }
    return maxAddress;
  }


  /**
   * Creates a KML Overlay element with the overlay image specified in
   * filename
   * 
   * @param fileName
   *            filename of the overlay image
   * @return KML Overlay element
   */
  private Element createCoverage(final String fileName) {
    double bounds[] = getBounds();
    Double latMax = bounds[0];
    Double latMin = bounds[1];
    Double longMax = bounds[2];
    Double longMin = bounds[3];
    Element north = this.theKmlFile.createElement("north");
    north.appendChild(this.theKmlFile.createTextNode(latMax.toString()));

    Element south = this.theKmlFile.createElement("south");
    south.appendChild(this.theKmlFile.createTextNode(latMin.toString()));

    Element east = this.theKmlFile.createElement("east");
    east.appendChild(this.theKmlFile.createTextNode(longMax.toString()));

    Element west = this.theKmlFile.createElement("west");
    west.appendChild(this.theKmlFile.createTextNode(longMin.toString()));

    Element box = this.theKmlFile.createElement("LatLonBox");
    box.appendChild(north);
    box.appendChild(south);
    box.appendChild(east);
    box.appendChild(west);

    Element icon = this.theKmlFile.createElement("Icon");
    Element href = this.theKmlFile.createElement("href");
    href.appendChild(this.theKmlFile.createTextNode(this.pathInKmz + fileName));
    icon.appendChild(href);
    Element overlay = this.theKmlFile.createElement("GroundOverlay");
    overlay.appendChild(box);
    overlay.appendChild(icon);
    return overlay;
  }

  /**
   * 
   * @param argb
   *            color values of the image, row by row
   * @param fileName
   *            filename of the image to be written
   */
  private void writeImage(final int[] argb, final int width, final int height, final String fileName) {
    File filesFolder = new File(this.resultPath+"/"+this.pathInKmz);
    if (!filesFolder.exists()) {
      filesFolder.mkdir();
    }

    if (width > 0) {
      BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
      image.setRGB(0, 0, width, height, argb, 0, width);

      try {
        ImageIO.write(image, "PNG", new File(this.resultPath + "/" +this.pathInKmz + fileName));
      } catch (IOException e) {
        // The heat-map overlay the KML references. Missing it does not stop
        // the .kmz opening, it just renders a map with nothing on it -
        // which reads as "the simulation found no coverage" rather than as
        // a failed write.
        this.error("Could not write the heat map overlay " + fileName, e);
      }
    }
  }

  /**
   * 
   * @param channel
   *            number of the wireless channel
   * @return Color of the according channel
   */
  private Color getChannelColor(final int channel) {
    switch (channel) {
      case 1:
        return Color.GREEN;
      case 2:
        return Color.BLACK;
      case 3:
        return Color.CYAN;
      case 4:
        return Color.BLUE;
      case 5:
        return Color.YELLOW;
      case 6:
        float[] hsb = Color.RGBtoHSB(200, 240, 180, null);
        return Color.getHSBColor(hsb[0], hsb[1], hsb[2]);
      case 7:
        return new Color(0, 255, 255);
      case 8:
        return new Color(128, 0, 0);
      case 9:
        return new Color(0, 128, 0);
      case 10:
        return new Color(0, 0, 128);
      case 11:
        return Color.RED;
      case 12:
        return new Color(128, 0, 128);
      default:
        break;
    }
    return new Color(255, 255, 255);
  }
}