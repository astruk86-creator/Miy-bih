package ua.miybih;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    static final int BG = 0xFF0F1A14, CARD = 0xFF16251C, INK = 0xFFEEF5EF, MUTE = 0xFF8FA597,
            ACC = 0xFFC6FF3D, RED = 0xFFFF5A4F, ORANGE = 0xFFFFB020, GREEN = 0xFF3DDC84;

    TextView dist, time, pace, spd, gps, hist;
    Button go, stop;
    TrackView map;
    final Handler h = new Handler(Looper.getMainLooper());
    final Runnable tick = new Runnable() { public void run() { render(); h.postDelayed(this, 500); } };

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    TextView tv(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(sp); t.setTextColor(color); t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    GradientDrawable box(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(r));
        return g;
    }

    LinearLayout stat(TextView value, String label) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(box(CARD, 14));
        c.setPadding(dp(6), dp(12), dp(6), dp(12));
        c.addView(value);
        TextView l = tv(13, MUTE, false); l.setText(label);
        c.addView(l);
        return c;
    }

    Button btn(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text); b.setAllCaps(false); b.setTextSize(20); b.setTextColor(fg);
        b.setTypeface(Typeface.DEFAULT_BOLD); b.setBackground(box(bg, 16));
        b.setStateListAnimator(null);
        return b;
    }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv(20, INK, true); title.setText("Мій біг"); title.setGravity(Gravity.START);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        gps = tv(13, MUTE, false);
        head.addView(gps);
        root.addView(head);

        dist = tv(96, INK, true); dist.setText("0.00");
        root.addView(dist);
        TextView unit = tv(18, MUTE, false); unit.setText("кілометрів");
        root.addView(unit);

        LinearLayout row = new LinearLayout(this);
        time = tv(24, INK, true); pace = tv(24, INK, true); spd = tv(24, INK, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(4), 0, dp(4), 0);
        row.addView(stat(time, "час"), lp);
        row.addView(stat(pace, "темп, хв/км"), lp);
        row.addView(stat(spd, "км/год"), lp);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        rowLp.setMargins(0, dp(14), 0, dp(14));
        root.addView(row, rowLp);

        map = new TrackView(this);
        map.setBackground(box(CARD, 14));
        root.addView(map, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout btns = new LinearLayout(this);
        go = btn("Старт", ACC, BG);
        stop = btn("Фініш", RED, 0xFFFFFFFF);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, dp(64), 1);
        bl.setMargins(dp(4), 0, dp(4), 0);
        btns.addView(go, bl);
        btns.addView(stop, bl);
        LinearLayout.LayoutParams btnsLp = new LinearLayout.LayoutParams(-1, -2);
        btnsLp.setMargins(0, dp(14), 0, dp(10));
        root.addView(btns, btnsLp);

        TextView ht = tv(14, MUTE, false); ht.setText("Історія пробіжок"); ht.setGravity(Gravity.START);
        root.addView(ht);
        ScrollView sv = new ScrollView(this);
        hist = tv(14, INK, false); hist.setGravity(Gravity.START);
        hist.setPadding(0, dp(4), 0, dp(4));
        sv.addView(hist);
        root.addView(sv, new LinearLayout.LayoutParams(-1, dp(110)));

        setContentView(root);

        go.setOnClickListener(v -> onGo());
        stop.setOnClickListener(v -> onFinish());
        showHistory();
    }

    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    void onGo() {
        if (RunService.state == 1) { send("pause"); return; }
        if (!hasLocation()) {
            ArrayList<String> p = new ArrayList<>();
            p.add(Manifest.permission.ACCESS_FINE_LOCATION);
            p.add(Manifest.permission.ACCESS_COARSE_LOCATION);
            if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
            requestPermissions(p.toArray(new String[0]), 1);
            return;
        }
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            Toast.makeText(this, "Увімкни геолокацію (GPS) у шторці телефону", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            return;
        }
        askBattery();
        send("start");
    }

    void askBattery() {
        SharedPreferences sp = getSharedPreferences("app", MODE_PRIVATE);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm.isIgnoringBatteryOptimizations(getPackageName()) || sp.getBoolean("askedBattery", false)) return;
        sp.edit().putBoolean("askedBattery", true).apply();
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception ignored) {}
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (hasLocation()) onGo();
        else Toast.makeText(this, "Без дозволу на геолокацію дистанцію не порахувати", Toast.LENGTH_LONG).show();
    }

    void onFinish() {
        if (RunService.state == 0) return;
        String msg = String.format(Locale.US, "Готово: %.2f км за %s",
                RunService.dist / 1000, RunService.fmt(RunService.now() / 1000.0));
        send("stop");
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        h.postDelayed(this::showHistory, 300);
    }

    void send(String action) {
        Intent i = new Intent(this, RunService.class).setAction(action);
        if (action.equals("start")) startForegroundService(i); else startService(i);
        h.postDelayed(this::render, 100);
    }

    void render() {
        int st = RunService.state;
        double s = RunService.now() / 1000.0, km = RunService.dist / 1000;
        dist.setText(String.format(Locale.US, "%.2f", km));
        time.setText(RunService.fmt(s));
        pace.setText(km > 0.02 ? RunService.fmt(s / km) : "–");
        spd.setText(String.format(Locale.US, "%.1f", s > 0 ? km / (s / 3600) : 0));
        go.setText(st == 1 ? "Пауза" : st == 2 ? "Продовжити" : "Старт");
        stop.setEnabled(st != 0);
        stop.setAlpha(st != 0 ? 1f : 0.35f);
        long since = SystemClock.elapsedRealtime() - RunService.lastFix;
        if (st == 0) { gps.setText("● GPS: чекає старту"); gps.setTextColor(MUTE); }
        else if (st == 2) { gps.setText("● Пауза"); gps.setTextColor(MUTE); }
        else if (RunService.lastFix == 0 || since > 15000) { gps.setText("● Шукаю GPS…"); gps.setTextColor(ORANGE); }
        else {
            float a = RunService.acc;
            gps.setText(String.format(Locale.US, "● GPS ±%d м", Math.round(a)));
            gps.setTextColor(a <= 20 ? GREEN : a <= 35 ? ORANGE : RED);
        }
        map.invalidate();
    }

    void showHistory() {
        String list = getSharedPreferences("runs", MODE_PRIVATE).getString("list", "");
        if (list.isEmpty()) { hist.setText("Поки порожньо"); return; }
        SimpleDateFormat f = new SimpleDateFormat("dd.MM HH:mm", Locale.US);
        StringBuilder b = new StringBuilder();
        for (String r : list.split("\n")) {
            String[] p = r.split(";");
            if (p.length < 3) continue;
            double m = Double.parseDouble(p[1]), sec = Double.parseDouble(p[2]);
            if (b.length() > 0) b.append('\n');
            b.append(f.format(new Date(Long.parseLong(p[0])))).append("   ")
             .append(String.format(Locale.US, "%.2f км", m / 1000)).append(" · ")
             .append(RunService.fmt(sec)).append(" · ")
             .append(m > 0 ? RunService.fmt(sec / (m / 1000)) : "–").append("/км");
        }
        hist.setText(b.toString());
    }

    static class TrackView extends View {
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG);

        TrackView(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            line.setColor(ACC); line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(4 * d);
            line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
            dot.setColor(0xFFFFFFFF);
            text.setColor(MUTE); text.setTextSize(14 * d); text.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas c) {
            ArrayList<double[]> p;
            synchronized (RunService.pts) { p = new ArrayList<>(RunService.pts); }
            int w = getWidth(), h = getHeight();
            if (p.size() < 2) {
                c.drawText(RunService.state == 0 ? "Тут буде твій маршрут" : "Маршрут малюється…", w / 2f, h / 2f, text);
                return;
            }
            double la0 = 1e9, la1 = -1e9, lo0 = 1e9, lo1 = -1e9;
            for (double[] q : p) {
                la0 = Math.min(la0, q[0]); la1 = Math.max(la1, q[0]);
                lo0 = Math.min(lo0, q[1]); lo1 = Math.max(lo1, q[1]);
            }
            double k = Math.cos(Math.toRadians((la0 + la1) / 2));
            double sx = Math.max((lo1 - lo0) * k, 1e-5), sy = Math.max(la1 - la0, 1e-5);
            double pad = 30 * getResources().getDisplayMetrics().density;
            double sc = Math.min((w - pad) / sx, (h - pad) / sy);
            double cla = (la0 + la1) / 2, clo = (lo0 + lo1) / 2;
            Path path = new Path();
            float x = 0, y = 0;
            for (int i = 0; i < p.size(); i++) {
                x = (float) (w / 2.0 + (p.get(i)[1] - clo) * k * sc);
                y = (float) (h / 2.0 - (p.get(i)[0] - cla) * sc);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            c.drawPath(path, line);
            c.drawCircle(x, y, 6 * getResources().getDisplayMetrics().density, dot);
        }
    }
}
