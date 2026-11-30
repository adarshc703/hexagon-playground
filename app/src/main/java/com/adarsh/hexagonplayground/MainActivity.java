package com.adarsh.hexagonplayground;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.graphics.drawable.GradientDrawable;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_MODEL = 41;
    private final ArrayList<Uri> modelUris = new ArrayList<>();
    private final ArrayList<String> modelNames = new ArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout root, modelList;
    private TextView status, ram, device, backendInfo, selectedModel, output;
    private EditText prompt;
    private String backend = "CPU";
    private long engineHandle = 0;
    private ParcelFileDescriptor activeModelFd;
    private int selectedIndex = -1;
    private static native String nativeEngineStatus();
    private static native long nativeLoadModel(int fd, int context, int threads);
    private static native String nativeGenerate(long handle, String prompt, int maxTokens);
    private static native void nativeFreeModel(long handle);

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
        String[] choices = {"CPU (available)","Adreno 710 · OpenCL (not integrated)","Hexagon HTP v73 · NPU (not integrated)","Auto (CPU fallback)"};
        spinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choices));
        backendInfo = text("CPU is the active backend in this build.",13); backendInfo.setTextColor(0xFF9AA6BC);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(android.widget.AdapterView<?> p) {}
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id) {
                backend = pos == 3 ? "Auto → CPU" : "CPU";
                backendInfo.setText(pos == 0 || pos == 3 ? "Active backend: CPU" : "This accelerator is not compiled into this build. CPU remains active.");
            }
        });
        card(root,spinner); root.addView(backendInfo); root.addView(space(16));

        TextView mh=text("Models",19); mh.setTypeface(null,1); root.addView(mh);
        root.addView(button("＋  Import GGUF model",this::pickModel));
        modelList=column(); root.addView(modelList);
        selectedModel=text("No model loaded",13); selectedModel.setTextColor(0xFF9AA6BC); root.addView(selectedModel);
        root.addView(space(18));

        TextView ch=text("Chat",19); ch.setTypeface(null,1); root.addView(ch);
        prompt=new EditText(this); prompt.setHint("Type a prompt…"); prompt.setTextColor(0xFFFFFFFF);
        prompt.setHintTextColor(0xFF7F8AA0); prompt.setBackground(bg(0xFF171D2A,16)); pad(prompt,12); root.addView(prompt);
        root.addView(space(8));
        root.addView(button("Run inference",this::runInference));
        output=text("Model responses will appear here.",14); output.setTextColor(0xFFD6DCE8);
        card(root,output);
        TextView note=text("Runs locally on the phone. Initial build uses CPU inference; Adreno and Hexagon acceleration are not enabled yet. Large models and long contexts may exceed available RAM.",12);
        note.setTextColor(0xFF9AA6BC); root.addView(note);
    }
    private void refreshDashboard() {
        String soc = android.os.Build.MODEL;
        if (android.os.Build.VERSION.SDK_INT >= 31) soc = android.os.Build.SOC_MODEL;
        device.setText("Device: "+android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL+" • "+soc);
        ActivityManager.MemoryInfo mi=new ActivityManager.MemoryInfo();
        ((ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mi);
        ram.setText(String.format(Locale.US,"RAM: %d MB available / %d MB total",mi.availMem/(1024*1024),mi.totalMem/(1024*1024)));
        String s; try { s=nativeEngineStatus(); } catch(Throwable e) { s="Native engine unavailable"; }
        status.setText("Engine: "+s);
    }
    private void pickModel() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType("*/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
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
            TextView name=text(modelNames.get(n),13); name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1)); row.addView(name);
            row.addView(button("Load",()->loadModel(index)));
            row.addView(button("×",()->{modelNames.remove(index);modelUris.remove(index);if(selectedIndex==index)unloadModel();renderModels();}));
            card(modelList,row);
        }
    }
    private void loadModel(int index) {
        selectedModel.setText("Loading "+modelNames.get(index)+" …");
        status.setText("Engine: loading model; this may take a while.");
        worker.execute(() -> {
            ParcelFileDescriptor pfd = null;
            try {
                pfd = getContentResolver().openFileDescriptor(modelUris.get(index), "r");
                if (pfd == null) throw new IllegalStateException("Could not open selected model file.");
                long handle = nativeLoadModel(pfd.getFd(), 512, 3);
                if (handle == 0) throw new IllegalStateException("llama.cpp could not load this GGUF. Check the file and available memory.");
                if (engineHandle != 0) nativeFreeModel(engineHandle);
                if (activeModelFd != null) activeModelFd.close();
                engineHandle = handle; activeModelFd = pfd; pfd = null; selectedIndex = index;
                main.post(() -> { selectedModel.setText("Loaded: "+modelNames.get(index)+" • context 512"); status.setText("Engine: model loaded · CPU"); output.setText("Ready. Ask your first question."); });
            } catch (Exception e) {
                if (pfd != null) try { pfd.close(); } catch(Exception ignored) {}
                String message = e.getMessage() == null ? e.toString() : e.getMessage();
                main.post(() -> { selectedModel.setText("Model load failed"); status.setText("Engine: load failed"); new AlertDialog.Builder(this).setTitle("Could not load model").setMessage(message).setPositiveButton("OK",null).show(); });
            }
        });
    }
    private void unloadModel() {
        worker.execute(() -> {
            if(engineHandle!=0) nativeFreeModel(engineHandle);
            engineHandle=0; selectedIndex=-1;
            if(activeModelFd!=null) try { activeModelFd.close(); } catch(Exception ignored) {}
            activeModelFd=null;
            main.post(() -> selectedModel.setText("No model loaded"));
        });
    }
    private void runInference() {
        String question=prompt.getText().toString().trim();
        if(question.isEmpty()) return;
        if(engineHandle==0) { new AlertDialog.Builder(this).setMessage("Import and load a GGUF model first.").setPositiveButton("OK",null).show(); return; }
        output.setText("Generating…");
        worker.execute(() -> {
            String answer;
            try { answer=nativeGenerate(engineHandle,question,128); }
            catch(Throwable e) { answer="Inference error: "+e.getMessage(); }
            final String result=answer;
            main.post(() -> output.setText(result));
        });
    }
    @Override protected void onDestroy() {
        worker.execute(() -> {
            if(engineHandle!=0) nativeFreeModel(engineHandle);
            if(activeModelFd!=null) try { activeModelFd.close(); } catch(Exception ignored) {}
        });
        worker.shutdown();
        super.onDestroy();
    }
}