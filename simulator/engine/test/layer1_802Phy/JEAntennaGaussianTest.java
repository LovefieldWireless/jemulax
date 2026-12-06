package layer1_802Phy;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import util.Vector3d;

class JEAntennaGaussianTest {
    @TempDir Path temp;
    private JEAntenna gaussian(double gain) {
        var antenna=new JEAntenna(0,0,1,gain,0);antenna.setGaussianPattern(true);return antenna;
    }
    private Vector3d path(double degrees) {return new Vector3d(Math.cos(Math.toRadians(degrees)),Math.sin(Math.toRadians(degrees)),0);}

    @Test void twentyDbiHasExpectedHalfPowerWidthAndSmoothRollOff() {
        var antenna=gaussian(20);double half=antenna.getApertureAngle();
        assertEquals(9.540372,half,1e-5);
        assertEquals(20,antenna.getGainIndBForDirection(path(0),0,0,0),1e-10);
        assertEquals(20-10*Math.log10(2),antenna.getGainIndBForDirection(path(half),0,0,0),1e-10);
        assertEquals(20-40*Math.log10(2),antenna.getGainIndBForDirection(path(2*half),0,0,0),1e-10);
        assertTrue(antenna.getGainIndBForDirection(path(half*.5),0,0,0)>antenna.getGainIndBForDirection(path(half),0,0,0));
        assertTrue(Double.isFinite(antenna.getGainIndBForDirection(path(180),0,0,0)));
    }

    @Test void lowerGainProducesBroaderGroundCone() {
        var satellite=gaussian(20);var ground=gaussian(10);
        assertEquals(Math.sqrt(10),ground.getApertureAngle()/satellite.getApertureAngle(),1e-12);
        assertEquals(60.33861736347528,ground.getApertureAngle()*2,1e-5);
        assertTrue(ground.getApertureAngle()>satellite.getApertureAngle());
    }

    @Test void tracedGainAutomaticallyChangesBeamwidthWithoutLosingPattern() throws Exception {
        var antenna=gaussian(20);
        var file=temp.resolve("gain.txt");Files.writeString(file,"0 enu 0 0 1 20\n1 enu 0 0 1 30\n");antenna.loadTrace(file.toString(),0);
        var origin=new Vector3d();origin.setLatLong(0,0);origin.setAlt(550000);
        var initial=antenna.at(0,origin);var narrowed=antenna.at(1000,origin);
        assertTrue(initial.isGaussian());assertTrue(narrowed.isGaussian());
        assertEquals(Math.sqrt(10),initial.getApertureAngle()/narrowed.getApertureAngle(),1e-12);
        assertEquals(30-10*Math.log10(2),narrowed.getGainIndBForDirection(path(narrowed.getApertureAngle()),0,0,0),1e-10);
        assertEquals(20,antenna.getGain_dBi());
    }

    @Test void explicitLegacyAngleStillUsesStepPattern() {
        var antenna=new JEAntenna(0,0,1,20,5);
        assertFalse(antenna.isGaussian());assertEquals(5,antenna.getApertureAngle());
        assertEquals(20,antenna.getGainIndBForDirection(path(4),0,0,0),1e-10);
        assertTrue(antenna.getGainIndBForDirection(path(6),0,0,0)<20);
        assertThrows(IllegalArgumentException.class,()->JEAntenna.gaussianHalfAngleDegrees(Double.NaN));
    }
}
