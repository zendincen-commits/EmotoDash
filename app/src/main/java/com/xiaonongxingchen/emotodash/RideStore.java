package com.xiaonongxingchen.emotodash;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** SQLite storage for recorded rides + track points. Simple and robust. */
public class RideStore extends SQLiteOpenHelper {
    private static RideStore instance;

    public static synchronized RideStore get(Context c) {
        if (instance == null) instance = new RideStore(c.getApplicationContext());
        return instance;
    }

    private RideStore(Context c) { super(c, "emotodash.db", null, 2); }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE rides(id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "start_ms INTEGER,end_ms INTEGER,distance_m REAL,duration_ms INTEGER," +
                "moving_ms INTEGER,avg_kmh REAL,max_kmh REAL,max_lean_l REAL,max_lean_r REAL," +
                "max_g REAL)");
        db.execSQL("CREATE TABLE points(id INTEGER PRIMARY KEY AUTOINCREMENT,ride_id INTEGER," +
                "lat REAL,lon REAL,time_ms INTEGER,speed_kmh REAL,alt REAL,lean REAL)");
        db.execSQL("CREATE INDEX idx_points_ride ON points(ride_id)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        // v1 -> v2 (v2.16): max G per ride + lean per track point.
        // Old rows keep NULLs, read back as NaN ("no data").
        if (oldV < 2) {
            try { db.execSQL("ALTER TABLE rides ADD COLUMN max_g REAL"); }
            catch (Throwable ignored) {}
            try { db.execSQL("ALTER TABLE points ADD COLUMN lean REAL"); }
            catch (Throwable ignored) {}
        }
    }

    public static class Ride {
        public long id, startMs, endMs, durationMs, movingMs;
        public double distanceM, avgKmh, maxKmh, maxLeanL, maxLeanR;
        public double maxG = Double.NaN; // NaN = recorded before v2.16
    }

    public static class Pt {
        public double lat, lon, speedKmh, alt;
        public double lean = Double.NaN; // NaN = recorded before v2.16
        public long timeMs;
    }

    public long createRide(long startMs) {
        ContentValues v = new ContentValues();
        v.put("start_ms", startMs);
        return getWritableDatabase().insert("rides", null, v);
    }

    public void addPoint(long rideId, double lat, double lon, long timeMs, double speedKmh, double alt) {
        addPoint(rideId, lat, lon, timeMs, speedKmh, alt, Double.NaN);
    }

    public void addPoint(long rideId, double lat, double lon, long timeMs,
                         double speedKmh, double alt, double lean) {
        ContentValues v = new ContentValues();
        v.put("ride_id", rideId); v.put("lat", lat); v.put("lon", lon);
        v.put("time_ms", timeMs); v.put("speed_kmh", speedKmh); v.put("alt", alt);
        if (!Double.isNaN(lean)) v.put("lean", lean);
        try { getWritableDatabase().insert("points", null, v); }
        catch (Throwable t) {
            // pre-v2 schema without lean column: retry without it
            v.remove("lean");
            getWritableDatabase().insert("points", null, v);
        }
    }

    public void finishRide(long id, long endMs, double distanceM, long durationMs, long movingMs,
                           double avgKmh, double maxKmh, double maxLeanL, double maxLeanR) {
        finishRide(id, endMs, distanceM, durationMs, movingMs, avgKmh, maxKmh,
                maxLeanL, maxLeanR, Double.NaN);
    }

    public void finishRide(long id, long endMs, double distanceM, long durationMs, long movingMs,
                           double avgKmh, double maxKmh, double maxLeanL, double maxLeanR,
                           double maxG) {
        ContentValues v = new ContentValues();
        v.put("end_ms", endMs); v.put("distance_m", distanceM); v.put("duration_ms", durationMs);
        v.put("moving_ms", movingMs); v.put("avg_kmh", avgKmh); v.put("max_kmh", maxKmh);
        v.put("max_lean_l", maxLeanL); v.put("max_lean_r", maxLeanR);
        if (!Double.isNaN(maxG)) v.put("max_g", maxG);
        try {
            getWritableDatabase().update("rides", v, "id=?", new String[]{String.valueOf(id)});
        } catch (Throwable t) {
            v.remove("max_g");
            getWritableDatabase().update("rides", v, "id=?", new String[]{String.valueOf(id)});
        }
    }

    public List<Ride> listRides() {
        List<Ride> out = new ArrayList<>();
        Cursor cur = getReadableDatabase().query("rides", null, "end_ms IS NOT NULL", null,
                null, null, "start_ms DESC");
        while (cur.moveToNext()) {
            Ride r = new Ride();
            r.id = cur.getLong(cur.getColumnIndexOrThrow("id"));
            r.startMs = cur.getLong(cur.getColumnIndexOrThrow("start_ms"));
            r.endMs = cur.getLong(cur.getColumnIndexOrThrow("end_ms"));
            r.distanceM = cur.getDouble(cur.getColumnIndexOrThrow("distance_m"));
            r.durationMs = cur.getLong(cur.getColumnIndexOrThrow("duration_ms"));
            r.movingMs = cur.getLong(cur.getColumnIndexOrThrow("moving_ms"));
            r.avgKmh = cur.getDouble(cur.getColumnIndexOrThrow("avg_kmh"));
            r.maxKmh = cur.getDouble(cur.getColumnIndexOrThrow("max_kmh"));
            r.maxLeanL = cur.getDouble(cur.getColumnIndexOrThrow("max_lean_l"));
            r.maxLeanR = cur.getDouble(cur.getColumnIndexOrThrow("max_lean_r"));
            int gi = cur.getColumnIndex("max_g");
            r.maxG = gi >= 0 && !cur.isNull(gi) ? cur.getDouble(gi) : Double.NaN;
            out.add(r);
        }
        cur.close();
        return out;
    }

    public List<Pt> points(long rideId) {
        List<Pt> out = new ArrayList<>();
        Cursor cur = getReadableDatabase().query("points", null, "ride_id=?",
                new String[]{String.valueOf(rideId)}, null, null, "time_ms ASC");
        while (cur.moveToNext()) {
            Pt p = new Pt();
            p.lat = cur.getDouble(cur.getColumnIndexOrThrow("lat"));
            p.lon = cur.getDouble(cur.getColumnIndexOrThrow("lon"));
            p.timeMs = cur.getLong(cur.getColumnIndexOrThrow("time_ms"));
            p.speedKmh = cur.getDouble(cur.getColumnIndexOrThrow("speed_kmh"));
            p.alt = cur.getDouble(cur.getColumnIndexOrThrow("alt"));
            int li = cur.getColumnIndex("lean");
            p.lean = li >= 0 && !cur.isNull(li) ? cur.getDouble(li) : Double.NaN;
            out.add(p);
        }
        cur.close();
        return out;
    }

    public void deleteRide(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("points", "ride_id=?", new String[]{String.valueOf(id)});
        db.delete("rides", "id=?", new String[]{String.valueOf(id)});
    }
}
