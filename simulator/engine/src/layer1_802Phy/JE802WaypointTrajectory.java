package layer1_802Phy;

import java.util.ArrayList;
import java.util.List;
import kernel.JETime;
import org.w3c.dom.Element;
import util.Vector3d;

/** XML waypoints: great-circle horizontal motion and linear altitude, evaluated at simulation time. */
final class JE802WaypointTrajectory {
    private record Waypoint(double time, Vector3d unit, double altitude) { }
    private final List<Waypoint> points = new ArrayList<>();

    JE802WaypointTrajectory(Element mobility) {
        double offset = number(mobility, "offsetTime_ms", 0);
        var nodes = mobility.getElementsByTagName("Waypoint");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            double time = number(node, "time_ms", Double.NaN) + offset;
            double lat = number(node, "latitude", Double.NaN);
            double lon = number(node, "longitude", Double.NaN);
            double altitude = number(node, "altitude_m", Double.NaN);
            if (!Double.isFinite(time) || Math.abs(lat) > 90 || Math.abs(lon) > 180 || altitude <= -Vector3d.earthRadius) {
                throw new IllegalArgumentException("Waypoint latitude, longitude or altitude is out of range");
            }
            Vector3d unit = new Vector3d(); unit.setLatLong(lat, lon); unit = unit.normalize();
            if (!points.isEmpty()) {
                Waypoint previous = points.get(points.size()-1);
                if (time <= previous.time()) throw new IllegalArgumentException("Waypoint times must be strictly increasing");
                if (previous.unit().dot(unit) < -.999999) throw new IllegalArgumentException("Antipodal waypoints need an intermediate point");
            }
            points.add(new Waypoint(time, unit, altitude));
        }
        if (points.size() < 2) throw new IllegalArgumentException("Mobile XML trajectories need at least two Waypoints");
    }

    Vector3d at(double time) {
        if (time <= points.get(0).time()) return position(points.get(0));
        for (int i = 1; i < points.size(); i++) {
            Waypoint right = points.get(i), left = points.get(i-1);
            if (time <= right.time()) {
                double fraction = (time-left.time())/(right.time()-left.time());
                double angle = Math.acos(Math.max(-1, Math.min(1, left.unit().dot(right.unit()))));
                Vector3d unit = angle < 1e-8 ? left.unit() : left.unit().scale(Math.sin((1-fraction)*angle)/Math.sin(angle))
                        .add(right.unit().scale(Math.sin(fraction*angle)/Math.sin(angle))).normalize();
                double altitude = left.altitude()+(right.altitude()-left.altitude())*fraction;
                return unit.scale(Vector3d.earthRadius+altitude);
            }
        }
        return position(points.get(points.size()-1));
    }

    List<JE802LocationInfo> locations() {
        List<JE802LocationInfo> locations = new ArrayList<>();
        for (Waypoint point : points) {
            Vector3d p = position(point);
            locations.add(new JE802LocationInfo(p.getX(),p.getY(),p.getZ(),new JETime(point.time()),0));
        }
        return locations;
    }
    private static Vector3d position(Waypoint point) { return point.unit().scale(Vector3d.earthRadius+point.altitude()); }
    private static double number(Element element, String name, double fallback) {
        double value = element.hasAttribute(name) ? Double.parseDouble(element.getAttribute(name)) : fallback;
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Waypoint " + name + " must be finite");
        return value;
    }
}
