package layer1_802Phy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import util.Vector3d;

/** Time-ordered antenna commands. Times in file are seconds; API times are milliseconds. */
public final class JEAntennaTrace {
    public record Command(double timeMs, String mode, double x, double y, double z, double gainDbi) { }
    private final List<Command> commands;

    public JEAntennaTrace(String filename, double offsetMs) {
        if (!Double.isFinite(offsetMs)) throw new IllegalArgumentException("Antenna trace offset must be finite");
        var parsed=new ArrayList<Command>();
        var file=emulator.JE802Starter.resolveFile(filename).toPath();
        try {
            int lineNumber=0;
            for (String line:Files.readAllLines(file,StandardCharsets.UTF_8)) {
                lineNumber++;
                String data=line.split("#",2)[0].trim();
                if(data.isEmpty()) continue;
                try {
                    String[] f=data.split("\\s+");
                    if(f.length!=6) throw new IllegalArgumentException("Expected time_s mode x y z gain_dBi");
                    double time=Double.parseDouble(f[0])*1000+offsetMs;
                    String mode=f[1];
                    double x=Double.parseDouble(f[2]),y=Double.parseDouble(f[3]),z=Double.parseDouble(f[4]),gain=Double.parseDouble(f[5]);
                    if(!Double.isFinite(time)||!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||!Double.isFinite(gain))
                        throw new IllegalArgumentException("Values must be finite");
                    if(gain < -300 || gain > 300) throw new IllegalArgumentException("Gain must be between -300 and 300 dBi");
                    if(mode.equals("enu")) {
                        if(new Vector3d(x,y,z).getLength()==0) throw new IllegalArgumentException("Direction cannot be zero");
                    } else if(mode.equals("target")) {
                        if(Math.abs(x)>180 || Math.abs(y)>90 || z<=-Vector3d.earthRadius)
                            throw new IllegalArgumentException("Target longitude/latitude/altitude out of range");
                    } else throw new IllegalArgumentException("Mode must be enu or target");
                    if(!parsed.isEmpty() && time<=parsed.get(parsed.size()-1).timeMs())
                        throw new IllegalArgumentException("Times must be strictly increasing");
                    parsed.add(new Command(time,mode,x,y,z,gain));
                } catch(IllegalArgumentException e) {
                    throw new IllegalArgumentException("Invalid antenna trace at "+file+":"+lineNumber+": "+e.getMessage(),e);
                }
            }
        } catch(java.io.IOException e) { throw new IllegalArgumentException("Cannot read antenna trace "+file,e); }
        if(parsed.isEmpty()) throw new IllegalArgumentException("Antenna trace must contain at least one command: "+file);
        commands=List.copyOf(parsed);
    }

    public List<Command> commands() { return commands; }

    public Command commandAt(double timeMs) {
        if(!Double.isFinite(timeMs)) throw new IllegalArgumentException("Antenna query time must be finite");
        int low=0,high=commands.size()-1;
        while(low<high) { int mid=(low+high+1)/2; if(commands.get(mid).timeMs()<=timeMs) low=mid; else high=mid-1; }
        return commands.get(low);
    }

    public JEAntenna at(double timeMs, Vector3d origin, double halfAngle) {
        Command c=commandAt(timeMs);
        Vector3d local;
        if(c.mode().equals("enu")) local=new Vector3d(c.x(),c.y(),c.z()).normalize();
        else {
            Vector3d target=new Vector3d();target.setLatLong(c.y(),c.x());target.setAlt(c.z());
            Vector3d direction=target.sub(origin);
            if(direction.getLength()<1e-9) throw new IllegalArgumentException("Antenna target coincides with station");
            direction=direction.normalize();
            double lat=Math.toRadians(origin.getLat()),lon=Math.toRadians(origin.getLon());
            local=new Vector3d(direction.dot(new Vector3d(-Math.sin(lon),Math.cos(lon),0)),
                direction.dot(new Vector3d(-Math.sin(lat)*Math.cos(lon),-Math.sin(lat)*Math.sin(lon),Math.cos(lat))),
                direction.dot(new Vector3d(Math.cos(lat)*Math.cos(lon),Math.cos(lat)*Math.sin(lon),Math.sin(lat))));
        }
        // Construction recalculates off-axis gain from the current on-axis gain.
        return new JEAntenna(local.getX(),local.getY(),local.getZ(),c.gainDbi(),halfAngle);
    }

    public String toJson() {
        var result=new StringBuilder("[");
        for(Command c:commands) {
            if(result.length()>1) result.append(',');
            result.append('[').append(c.timeMs()).append(",\"").append(c.mode()).append("\",")
                .append(c.x()).append(',').append(c.y()).append(',').append(c.z()).append(',').append(c.gainDbi()).append(']');
        }
        return result.append(']').toString();
    }
}
