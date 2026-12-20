package app.drivedeck;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;

/** Speed, heading and altitude from GPS. Works with no extra hardware. */
final class GpsSource implements LocationListener {

    private final LocationManager manager;
    private final Hub hub;
    private Location last;

    GpsSource(Context context, Hub hub) {
        this.manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        this.hub = hub;
    }

    void start() {
        if (manager == null || !manager.getAllProviders().contains(LocationManager.GPS_PROVIDER)) {
            hub.gpsState = Hub.GPS_UNAVAILABLE;
            return;
        }
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0, this, Looper.getMainLooper());
            hub.gpsState = manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    ? Hub.GPS_SEARCHING : Hub.GPS_OFF;
        } catch (SecurityException e) {
            hub.gpsState = Hub.GPS_NO_PERMISSION;
        }
    }

    void stop() {
        if (manager == null) return;
        try {
            manager.removeUpdates(this);
        } catch (SecurityException ignored) {
        }
    }

    @Override
    public void onLocationChanged(Location l) {
        float kmh;
        if (l.hasSpeed()) {
            kmh = l.getSpeed() * 3.6f;
        } else if (last != null && l.getTime() > last.getTime()) {
            kmh = last.distanceTo(l) / ((l.getTime() - last.getTime()) / 1000f) * 3.6f;
        } else {
            kmh = 0;
        }
        if (kmh < 2) kmh = 0; // GPS drifts a little when parked
        hub.gpsSpeedKmh = kmh;
        hub.gpsFixAtMs = SystemClock.elapsedRealtime();
        if (l.hasBearing() && kmh > 5) hub.headingDeg = l.getBearing();
        if (l.hasAltitude()) hub.altitudeM = l.getAltitude();
        last = l;
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) { }

    @Override
    public void onProviderEnabled(String provider) {
        hub.gpsState = Hub.GPS_SEARCHING;
    }

    @Override
    public void onProviderDisabled(String provider) {
        hub.gpsState = Hub.GPS_OFF;
    }
}
