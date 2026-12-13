package com.premium.musetool;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends Activity implements View.OnClickListener {
    private EditText etCookie, etPassword, etBatch;
    private Button btnSaveCookie, btnStartMeta;
    private LinearLayout listLayout;
    private SharedPreferences prefs;
    private Handler ui = new Handler(Looper.getMainLooper());
    private boolean isRunning = false;
    private AtomicInteger activeThreads = new AtomicInteger(0);

    // Timer for Cooldown
    private boolean isCooldown = false;
    private CountDownTimer cooldownTimer;

    // Colors (No Glow/Shadow, Solid Colors)
    private int colorBg = Color.parseColor("#0B0E14");
    private int colorCard = Color.parseColor("#151A22");
    private int colorText = Color.parseColor("#E2E8F0");
    private int colorAccent = Color.parseColor("#00E676"); // Neon Green
    private int colorPurple = Color.parseColor("#7C4DFF");
    private int colorRed = Color.parseColor("#FF5252");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("MusePrefs", MODE_PRIVATE);

        ScrollView mainScroll = new ScrollView(this);
        mainScroll.setBackgroundColor(colorBg);
        
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);

        // Title
        TextView title = new TextView(this);
        title.setText("MUSE TOOL PREMIUM");
        title.setTextSize(20);
        title.setTextColor(colorAccent);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        // Cookie Label
        TextView lblCookie = new TextView(this);
        lblCookie.setText("PASTE COOKIE");
        lblCookie.setTextSize(10);
        lblCookie.setTextColor(Color.GRAY);
        lblCookie.setPadding(0, 20, 0, 5);
        root.addView(lblCookie);

        // Cookie Input (Small & Scrollable)
        etCookie = new EditText(this);
        etCookie.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        etCookie.setSingleLine(false);
        etCookie.setMinLines(2);
        etCookie.setMaxLines(3);
        etCookie.setTextSize(11);
        etCookie.setTextColor(colorText);
        etCookie.setBackgroundColor(colorCard);
        etCookie.setPadding(15, 15, 15, 15);
        String savedCk = prefs.getString("cookie", "");
        if (!savedCk.isEmpty()) etCookie.setText(savedCk);
        root.addView(etCookie);

        // Save Cookie Button
        btnSaveCookie = new Button(this);
        btnSaveCookie.setText("SAVE COOKIE");
        btnSaveCookie.setTextSize(12);
        btnSaveCookie.setTextColor(Color.WHITE);
        GradientDrawable bgSave = new GradientDrawable();
        bgSave.setColor(colorPurple);
        bgSave.setCornerRadius(15);
        btnSaveCookie.setBackground(bgSave);
        btnSaveCookie.setOnClickListener(this);
        LinearLayout.LayoutParams pSave = new LinearLayout.LayoutParams(-1, 100);
        pSave.setMargins(0, 10, 0, 20);
        btnSaveCookie.setLayoutParams(pSave);
        root.addView(btnSaveCookie);

        // Password Input
        TextView lblPw = new TextView(this);
        lblPw.setText("PASSWORD");
        lblPw.setTextSize(10);
        lblPw.setTextColor(Color.GRAY);
        lblPw.setPadding(0, 0, 0, 5);
        root.addView(lblPw);

        etPassword = new EditText(this);
        etPassword.setText("arafat1234");
        etPassword.setSingleLine(true);
        etPassword.setTextSize(12);
        etPassword.setTextColor(colorText);
        etPassword.setBackgroundColor(colorCard);
        etPassword.setPadding(15, 15, 15, 15);
        root.addView(etPassword);

        // Batch Input
        TextView lblBatch = new TextView(this);
        lblBatch.setText("BATCH COUNT (1-3)");
        lblBatch.setTextSize(10);
        lblBatch.setTextColor(Color.GRAY);
        lblBatch.setPadding(0, 15, 0, 5);
        root.addView(lblBatch);

        etBatch = new EditText(this);
        etBatch.setInputType(InputType.TYPE_CLASS_NUMBER);
        etBatch.setText("1");
        etBatch.setSingleLine(true);
        etBatch.setTextSize(12);
        etBatch.setTextColor(colorText);
        etBatch.setBackgroundColor(colorCard);
        etBatch.setPadding(15, 15, 15, 15);
        root.addView(etBatch);

        // Start Button
        btnStartMeta = new Button(this);
        btnStartMeta.setText("START META CREATE");
        btnStartMeta.setTextSize(14);
        btnStartMeta.setTypeface(null, Typeface.BOLD);
        btnStartMeta.setTextColor(Color.BLACK);
        GradientDrawable bgStart = new GradientDrawable();
        bgStart.setColor(colorAccent);
        bgStart.setCornerRadius(15);
        btnStartMeta.setBackground(bgStart);
        btnStartMeta.setOnClickListener(this);
        LinearLayout.LayoutParams pStart = new LinearLayout.LayoutParams(-1, 120);
        pStart.setMargins(0, 20, 0, 20);
        btnStartMeta.setLayoutParams(pStart);
        root.addView(btnStartMeta);

        // List Layout for Accounts
        listLayout = new LinearLayout(this);
        listLayout.setOrientation(LinearLayout.VERTICAL);
        root.addView(listLayout);

        mainScroll.addView(root);
        setContentView(mainScroll);
    }

    @Override
    public void onClick(View v) {
        if (v == btnSaveCookie) {
            String ck = etCookie.getText().toString().trim();
            if (ck.length() < 20) {
                Toast.makeText(this, "Invalid Cookie Length!", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!ck.contains("hatch_native_auth_csrf") && !ck.contains("csrftoken")) {
                Toast.makeText(this, "Missing CSRF Token!", Toast.LENGTH_SHORT).show();
                return;
            }
            prefs.edit().putString("cookie", ck).apply();
            Toast.makeText(this, "Cookie Saved!", Toast.LENGTH_SHORT).show();
        } 
        else if (v == btnStartMeta) {
            if (isRunning || isCooldown) return;
            final String ck = etCookie.getText().toString().trim();
            
            if (!ck.contains("hatch_native_auth_csrf") && !ck.contains("csrftoken")) {
                Toast.makeText(this, "Save Valid Cookie First!", Toast.LENGTH_SHORT).show();
                return;
            }
            
            final String pw = etPassword.getText().toString().trim();
            int count = 1;
            try { count = Integer.parseInt(etBatch.getText().toString().trim()); } catch(Exception e){}
            if (count > 3) count = 3;
            if (count < 1) count = 1;
            
            isRunning = true;
            activeThreads.set(count);
            btnStartMeta.setEnabled(false);
            btnStartMeta.setText("RUNNING...");
            btnStartMeta.setBackgroundColor(Color.GRAY);
            listLayout.removeAllViews();
            
            for (int i = 1; i <= count; i++) {
                final int accId = i;
                runAccount(accId, pw, ck);
                try { Thread.sleep(500); } catch(Exception e){}
            }
        }
    }

    // ═══ COOLDOWN TIMER LOGIC ═══
    private void startCooldown() {
        isCooldown = true;
        btnStartMeta.setEnabled(false);
        btnStartMeta.setBackgroundColor(Color.parseColor("#555555")); // Dark gray during cooldown
        
        if (cooldownTimer != null) cooldownTimer.cancel();
        
        cooldownTimer = new CountDownTimer(60000, 1000) { // 60 seconds
            @Override
            public void onTick(long millisUntilFinished) {
                long secs = millisUntilFinished / 1000;
                btnStartMeta.setText("WAIT " + secs + "s (Cooldown)");
            }

            @Override
            public void onFinish() {
                isCooldown = false;
                btnStartMeta.setEnabled(true);
                btnStartMeta.setText("START META CREATE");
                btnStartMeta.setBackgroundColor(colorAccent);
            }
        }.start();
    }

    private void runAccount(final int accId, final String password, final String cookie) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                LinearLayout card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundColor(colorCard);
                card.setPadding(20, 20, 20, 20);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, 0, 0, 15);
                card.setLayoutParams(lp);

                final TextView tvTitle = new TextView(MainActivity.this);
                tvTitle.setText("ACCOUNT #" + accId);
                tvTitle.setTextColor(colorAccent);
                tvTitle.setTextSize(14);
                tvTitle.setTypeface(null, Typeface.BOLD);
                card.addView(tvTitle);

                final TextView tvLog = new TextView(MainActivity.this);
                tvLog.setTextSize(11);
                tvLog.setTextColor(colorText);
                tvLog.setPadding(0, 10, 0, 10);
                card.addView(tvLog);

                final Button btnCopy = new Button(MainActivity.this);
                btnCopy.setText("COPY EMAIL");
                btnCopy.setTextSize(12);
                btnCopy.setTextColor(Color.WHITE);
                GradientDrawable bgCopy = new GradientDrawable();
                bgCopy.setColor(colorPurple);
                bgCopy.setCornerRadius(10);
                btnCopy.setBackground(bgCopy);
                btnCopy.setVisibility(View.GONE);
                card.addView(btnCopy);

                listLayout.addView(card);

                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            updateLog(tvLog, "Creating Email...");
                            TempMail.MailAccount mail = TempMail.create();
                            if (mail == null) {
                                updateLog(tvLog, "❌ Email Create Failed");
                                return;
                            }
                            final String email = mail.email;
                            updateLog(tvLog, "✅ Email: " + email);
                            
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    btnCopy.setVisibility(View.VISIBLE);
                                    btnCopy.setOnClickListener(new View.OnClickListener() {
                                        @Override
                                        public void onClick(View v) {
                                            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                                            ClipData clip = ClipData.newPlainText("Email", email);
                                            clipboard.setPrimaryClip(clip);
                                            Toast.makeText(MainActivity.this, "Copied!", Toast.LENGTH_SHORT).show();
                                        }
                                    });
                                }
                            });

                            updateLog(tvLog, "Creating Meta ID...");
                            MetaCreator.MetaResult metaRes = MetaCreator.createMeta(email, password, "BD");
                            
                            if (!metaRes.success) {
                                updateLog(tvLog, "❌ Meta ID Failed: " + metaRes.error);
                                return;
                            }
                            updateLog(tvLog, "✅ Meta UID: " + metaRes.uid);

                            String csrf = "";
                            for (String part : cookie.split(";")) {
                                if (part.trim().startsWith("hatch_native_auth_csrf=")) {
                                    csrf = part.split("=", 2)[1].split("\\.")[0];
                                    break;
                                }
                            }

                            updateLog(tvLog, "Muse OTP Sending...");
                            String[] sessionCookie = new String[]{cookie};
                            String sendRes = MetaCreator.museSendOtp(email, "BD", cookie, csrf, sessionCookie);
                            if (!sendRes.equals("OK")) {
                                updateLog(tvLog, "❌ Muse Send: " + sendRes);
                                return;
                            }

                            updateLog(tvLog, "Waiting Muse OTP...");
                            String otp = TempMail.waitForOtp(mail, 300, new String[]{"muse", "ai", "no-reply"});
                            if (otp == null) {
                                updateLog(tvLog, "❌ OTP Timeout");
                                return;
                            }
                            updateLog(tvLog, "✅ OTP: " + otp);

                            updateLog(tvLog, "Confirming...");
                            String confRes = MetaCreator.museConfirmOtp(otp, email, sessionCookie[0], csrf);
                            
                            if (confRes.equals("OK")) {
                                updateLog(tvLog, "🎉 SUCCESS! Account Created.");
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() { 
                                        tvTitle.setText("✅ ACCOUNT #" + accId + " (SUCCESS)");
                                    }
                                });
                            } else {
                                updateLog(tvLog, "❌ Confirm Failed: " + confRes);
                            }
                        } catch (Exception e) {
                            updateLog(tvLog, "❌ Exception: " + e.getMessage());
                        } finally {
                            // ═══ WHEN ALL THREADS FINISH, START COOLDOWN ═══
                            if (activeThreads.decrementAndGet() == 0) {
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        isRunning = false;
                                        startCooldown(); // Starts 1 minute timer
                                    }
                                });
                            }
                        }
                    }
                }).start();
            }
        });
    }

    private void updateLog(final TextView log, final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                log.append(msg + "\n");
            }
        });
    }
}