package com.adarsh.hexagonplayground;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.graphics.drawable.GradientDrawable;
import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int PICK_MODEL = 41;
    private final ArrayList<Uri> modelUris = new ArrayList<>();
    private final ArrayList<String> modelNames = new ArrayList<>();
    private LinearLayout root, modelList;
    private TextView status, ram, device, backendInfo, selectedModel;
    private String backend = "CPU";
    private static native String nativeEngineStatus();

    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density); }
    private TextView text(String s, int size) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size);
        t.setTextColor(0xFFF1F3F8); return t;
    }
    private GradientDrawable bg(int color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void pad(View v, int p) { v.setPadding(dp(p),dp(p),dp(p),dp(p)); }
    private TextView button(String label, Runnable action) {
        TextView b = text(label, 15); b.setGravity(Gravity.CENTER); pad(b, 14);
        b.setBackground(bg(0xFF283044, 16)); b.setOnClickListener(v -> action.run()); return b;
    }
    private void card(LinearLayout parent, View child) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(12);
        child.setBackground(bg(0xFF171D2A, 20)); pad(child, 16); parent.addView(child, lp);
    }
    private View space(int h) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(1,dp(h))); return v; }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try { System.loadLibrary("hexagon_native"); } catch (Throwable ignored) {}
        buildUi(); refreshDashboard();
    }
    private void buildUi() {
        root = column(); root.setBackgroundColor(0xFF0D111B); pad(root, 18);
        ScrollView scroll = new ScrollView(this); scroll.addView(root); setContentView(scroll);
        TextView title = text("Hexagon Playground", 25); title.setTypeface(null,1); root.addView(title);
        TextView sub = text("On-device GGUF lab • Snapdragon", 13); sub.setTextColor(0xFF9AA6BC); root.addView(sub);
        root.addView(space(18));
        LinearLayout dash = column();
        device = text("Device: checking…", 15); dash.addView(device);
        ram = text("Memory: checking…", 15); dash.addView(ram);
        status = text("Engine: checking…", 13); status.setTextColor(0xFFFFC66D); dash.addView(status);
        card(root,dash);

        TextView heading = text("Compute backend",19); heading.setTypeface(null,1); root.addView(heading);
        Spinner spinner = new Spinner(this);
        String[] choices = {"CPU (baseline)","Adreno 710 · OpenCL (experimental)","Hexagon HTP v73 · NPU (experimental)","Auto"};
        spinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choices));
        backendInfo = text("Requested mode: CPU",13); backendInfo.setTextColor(0xFF9AA6BC);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(android.widget.AdapterView<?> p) {}
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id) {
                backend = new String[]{"CPU","Adreno OpenCL","Hexagon HTP v73","Auto"}[pos];
                backendInfo.setText("Requested mode: "+backend+"\nNot confirmed active until the native runtime reports it.");
            }
        });
        card(root,spinner); root.addView(backendInfo); root.addView(space(16));

        TextView mh=text("Models",19); mh.setTypeface(null,1); root.addView(mh);
        root.addView(button("＋  Import GGUF model",this::pickModel));
        modelList=column(); root.addView(modelList);
        selectedModel=text("No model selected",13); selectedModel.setTextColor(0xFF9AA6BC); root.addView(selectedModel);
        root.addView(space(18));

        TextView ch=text("Chat",19); ch.setTypeface(null,1); root.addView(ch);
        EditText prompt=new EditText(this); prompt.setHint("Type a prompt…"); prompt.setTextColor(0xFFFFFFFF);
        prompt.setHintTextColor(0xFF7F8AA0); prompt.setBackground(bg(0xFF171D2A,16)); pad(prompt,12); root.addView(prompt);
        root.addView(space(8));
        root.addView(button("Run inference",()->new AlertDialog.Builder(this).setTitle("Inference engine not ready")
            .setMessage("The Android UI and model picker are ready, but llama.cpp JNI inference is not integrated yet. No fake response will be generated.")
            .setPositiveButton("OK",null).show()));
        root.addView(space(10));
        TextView note=text("Telemetry: Android does not expose reliable NPU/GPU utilization percentages to ordinary apps. This starter shows RAM and backend status without inventing usage figures.",12);
        note.setTextColor(0xFF9AA6BC); root.addView(note);
    }
    private void refreshDashboard() {
        device.setText("Device: "+android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL+" • "+android.os.Build.SOC_MODEL);
        ActivityManager.MemoryInfo mi=new ActivityManager.MemoryInfo();
        ((ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mi);
        ram.setText(String.format(Locale.US,"RAM: %d MB available / %d MB total",mi.availMem/(1024*1024),mi.totalMem/(1024*1024)));
        String s; try { s=nativeEngineStatus(); } catch(Throwable e) { s="Native engine unavailable"; }
        status.setText("Engine: "+s);
    }
    private void pickModel() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType("*/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i,PICK_MODEL);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==PICK_MODEL && result==RESULT_OK && data!=null && data.getData()!=null) {
            Uri uri=data.getData(); String name=uri.getLastPathSegment(); if(name==null) name="Selected GGUF";
            try { getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch(Exception ignored) {}
            modelUris.add(uri); modelNames.add(name); renderModels();
        }
    }
    private void renderModels() {
        modelList.removeAllViews();
        for(int n=0;n<modelNames.size();n++) {
            final int index=n; LinearLayout row=new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name=text(modelNames.get(n),14); name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1)); row.addView(name);
            row.addView(button("Select",()->selectedModel.setText("Selected: "+modelNames.get(index))));
            row.addView(button("×",()->{modelNames.remove(index);modelUris.remove(index);renderModels();}));
            card(modelList,row);
        }
    }
}