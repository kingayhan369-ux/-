
package ir.translator.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.android.gms.tasks.Task;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    // ---------- UI ----------
    private ImageView imagePreview;
    private TextView resultText, langLabel, statusText;
    private EditText inputText;
    private PreviewView cameraPreview;
    private Button btnText, btnImage, btnCamera, btnTranslate, btnSwap;
    private ProgressBar progressBar;
    private LinearLayout panelText, panelImage, panelCamera;
    private FrameLayout cameraContainer;
    private ImageButton btnCapture;

    // ---------- ML Kit ----------
    private TextRecognizer textRecognizer;
    private LanguageIdentifier languageIdentifier;
    private Translator translatorEnFa, translatorFaEn;

    // ---------- Camera ----------
    private ProcessCameraProvider cameraProvider;
    private ImageCapture imageCapture;
    private ExecutorService cameraExecutor;
    private boolean isCameraRunning = false;
    private static final int REQ_CAMERA = 100;
    private static final int REQ_IMAGE = 101;

    // ---------- State ----------
    private String lastDetectedLang = "fa";
    private Bitmap lastImageBitmap = null;
    private Bitmap lastTranslatedBitmap = null;
    private int currentMode = 0; // 0=text, 1=image, 2=camera

    // ---------- Colors ----------
    private int bgColor, cardColor, accentColor, inkColor, mutedColor;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        bgColor = 0xFF0F1115;
        cardColor = 0xFF1A1E26;
        accentColor = 0xFF22D3EE;
        inkColor = 0xFFF0F4FA;
        mutedColor = 0xFF8B97AD;

        buildUI();
        initMLKit();
        cameraExecutor = Executors.newSingleThreadExecutor();

        if (Build.VERSION.SDK_INT >= 23) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            }
        }
    }

    // ============================================================
    // UI Construction
    // ============================================================
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private GradientDrawable roundStroke(int color, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        g.setStroke(dp(1), stroke);
        return g;
    }

    private TextView makeText(String s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private Button makeButton(String s, int bg, int fg, int radius) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextColor(fg);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setBackground(round(bg, radius));
        return b;
    }

    private void buildUI() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bgColor);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));

        // ----- Title bar -----
        LinearLayout titleBar = new LinearLayout(this);
        titleBar.setOrientation(LinearLayout.HORIZONTAL);
        titleBar.setGravity(Gravity.CENTER_VERTICAL);
        titleBar.setPadding(0, dp(8), 0, dp(16));

        TextView title = makeText("🌐 مترجم تصویری", 20, inkColor);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        btnSwap = makeButton("⇄", cardColor, accentColor, 12);
        btnSwap.setOnClickListener(v -> swapLanguages());
        titleBar.addView(btnSwap, new LinearLayout.LayoutParams(dp(48), dp(48)));

        root.addView(titleBar);

        // ----- Language label -----
        langLabel = makeText("فارسی ← → انگلیسی", 13, mutedColor);
        langLabel.setGravity(Gravity.CENTER);
        langLabel.setPadding(0, 0, 0, dp(12));
        root.addView(langLabel);

        // ----- Mode selector -----
        LinearLayout modeBar = new LinearLayout(this);
        modeBar.setOrientation(LinearLayout.HORIZONTAL);
        modeBar.setGravity(Gravity.CENTER);

        btnText = makeButton("📝 متن", accentColor, 0xFF000000, 12);
        btnText.setOnClickListener(v -> switchMode(0));
        modeBar.addView(btnText, new LinearLayout.LayoutParams(0, dp(44), 1));

        btnImage = makeButton("🖼️ تصویر", cardColor, inkColor, 12);
        btnImage.setOnClickListener(v -> switchMode(1));
        modeBar.addView(btnImage, new LinearLayout.LayoutParams(0, dp(44), 1));

        btnCamera = makeButton("📷 دوربین", cardColor, inkColor, 12);
        btnCamera.setOnClickListener(v -> switchMode(2));
        modeBar.addView(btnCamera, new LinearLayout.LayoutParams(0, dp(44), 1));

        root.addView(modeBar, new LinearLayout.LayoutParams(-1, -2));
        root.addView(space(dp(12)));

        // ----- Panel: Text mode -----
        panelText = new LinearLayout(this);
        panelText.setOrientation(LinearLayout.VERTICAL);
        panelText.setBackground(roundStroke(cardColor, 0xFF2A303C, 16));
        panelText.setPadding(dp(12), dp(12), dp(12), dp(12));

        inputText = new EditText(this);
        inputText.setHint("متن را بنویس یا بچسبان...");
        inputText.setTextColor(inkColor);
        inputText.setHintTextColor(mutedColor);
        inputText.setTextSize(16);
        inputText.setBackground(null);
        inputText.setGravity(Gravity.TOP | Gravity.START);
        inputText.setMinLines(4);
        inputText.setMaxLines(8);
        inputText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        inputText.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        panelText.addView(inputText, new LinearLayout.LayoutParams(-1, dp(140)));

        btnTranslate = makeButton("ترجمه کن", accentColor, 0xFF000000, 12);
        btnTranslate.setOnClickListener(v -> translateInputText());
        panelText.addView(btnTranslate, new LinearLayout.LayoutParams(-1, dp(48)));

        root.addView(panelText, new LinearLayout.LayoutParams(-1, -2));
        root.addView(space(dp(12)));

        // ----- Panel: Image mode -----
        panelImage = new LinearLayout(this);
        panelImage.setOrientation(LinearLayout.VERTICAL);
        panelImage.setBackground(roundStroke(cardColor, 0xFF2A303C, 16));
        panelImage.setPadding(dp(12), dp(12), dp(12), dp(12));
        panelImage.setVisibility(View.GONE);

        Button pickImage = makeButton("📂 انتخاب تصویر از گالری", accentColor, 0xFF000000, 12);
        pickImage.setOnClickListener(v -> pickImageFromGallery());
        panelImage.addView(pickImage, new LinearLayout.LayoutParams(-1, dp(48)));

        imagePreview = new ImageView(this);
        imagePreview.setAdjustViewBounds(true);
        imagePreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imagePreview.setBackground(round(0xFF0A0D12, 10));
        imagePreview.setMinimumHeight(dp(280));
        panelImage.addView(imagePreview, new LinearLayout.LayoutParams(-1, dp(320)));

        Button translateImage = makeButton("ترجمه‌ی تصویر", accentColor, 0xFF000000, 12);
        translateImage.setOnClickListener(v -> translateCurrentImage());
        panelImage.addView(translateImage, new LinearLayout.LayoutParams(-1, dp(48)));

        root.addView(panelImage, new LinearLayout.LayoutParams(-1, -2));
        root.addView(space(dp(12)));

        // ----- Panel: Camera mode -----
        panelCamera = new LinearLayout(this);
        panelCamera.setOrientation(LinearLayout.VERTICAL);
        panelCamera.setBackground(roundStroke(cardColor, 0xFF2A303C, 16));
        panelCamera.setPadding(dp(8), dp(8), dp(8), dp(8));
        panelCamera.setVisibility(View.GONE);

        cameraContainer = new FrameLayout(this);
        cameraContainer.setBackground(round(0xFF0A0D12, 10));
        cameraContainer.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(380)));

        cameraPreview = new PreviewView(this);
        cameraContainer.addView(cameraPreview, new FrameLayout.LayoutParams(-1, -1));

        btnCapture = new ImageButton(this);
        btnCapture.setImageBitmap(makeCircleButton());
        btnCapture.setOnClickListener(v -> captureAndTranslate());
        FrameLayout.LayoutParams capLp = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        capLp.setMargins(0, 0, 0, dp(16));
        cameraContainer.addView(btnCapture, capLp);

        panelCamera.addView(cameraContainer, new LinearLayout.LayoutParams(-1, dp(380)));

        root.addView(panelCamera, new LinearLayout.LayoutParams(-1, -2));
        root.addView(space(dp(12)));

        // ----- Result area -----
        LinearLayout resultCard = new LinearLayout(this);
        resultCard.setOrientation(LinearLayout.VERTICAL);
        resultCard.setBackground(roundStroke(cardColor, 0xFF2A303C, 16));
        resultCard.setPadding(dp(14), dp(14), dp(14), dp(14));

        TextView resultLabel = makeText("🔄 نتیجه‌ی ترجمه", 13, mutedColor);
        resultCard.addView(resultLabel);

        progressBar = new ProgressBar(this);
        progressBar.setVisibility(View.GONE);
        resultCard.addView(progressBar, new LinearLayout.LayoutParams(-2, -2));

        statusText = makeText("", 12, accentColor);
        statusText.setPadding(0, dp(6), 0, dp(6));
        resultCard.addView(statusText);

        resultText = makeText("ترجمه اینجا نمایش داده می‌شود...", 16, inkColor);
        resultText.setTextIsSelectable(true);
        resultText.setPadding(0, dp(6), 0, dp(6));
        resultText.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        resultCard.addView(resultText);

        root.addView(resultCard, new LinearLayout.LayoutParams(-1, -2));

        scroll.addView(root);
        setContentView(scroll);
    }

    private View space(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, h));
        return v;
    }

    private Bitmap makeCircleButton() {
        Bitmap b = Bitmap.createBitmap(dp(64), dp(64), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(dp(32), dp(32), dp(28), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(4));
        p.setColor(0xFF22D3EE);
        c.drawCircle(dp(32), dp(32), dp(22), p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF22D3EE);
        c.drawCircle(dp(32), dp(32), dp(14), p);
        return b;
    }

    // ============================================================
    // ML Kit init
    // ============================================================
    private void initMLKit() {
        textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        languageIdentifier = LanguageIdentification.getClient();

        TranslatorOptions enFa = new TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.PERSIAN)
                .build();
        translatorEnFa = Translation.getClient(enFa);

        TranslatorOptions faEn = new TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.PERSIAN)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build();
        translatorFaEn = Translation.getClient(faEn);
    }

    // ============================================================
    // Mode switching
    // ============================================================
    private void switchMode(int mode) {
        currentMode = mode;

        panelText.setVisibility(mode == 0 ? View.VISIBLE : View.GONE);
        panelImage.setVisibility(mode == 1 ? View.VISIBLE : View.GONE);
        panelCamera.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);

        btnText.setBackground(round(mode == 0 ? accentColor : cardColor, 12));
        btnText.setTextColor(mode == 0 ? 0xFF000000 : inkColor);
        btnImage.setBackground(round(mode == 1 ? accentColor : cardColor, 12));
        btnImage.setTextColor(mode == 1 ? 0xFF000000 : inkColor);
        btnCamera.setBackground(round(mode == 2 ? accentColor : cardColor, 12));
        btnCamera.setTextColor(mode == 2 ? 0xFF000000 : inkColor);

        if (mode == 2) {
            startCamera();
        } else {
            stopCamera();
        }
        statusText.setText("");
    }

    private void swapLanguages() {
        if (lastDetectedLang.equals("fa")) {
            lastDetectedLang = "en";
        } else {
            lastDetectedLang = "fa";
        }
        langLabel.setText(lastDetectedLang.equals("fa")
                ? "فارسی ← → انگلیسی"
                : "انگلیسی ← → فارسی");
        if (inputText.getText().length() > 0) {
            translateInputText();
        }
    }

    // ============================================================
    // Text translation
    // ============================================================
    private void translateInputText() {
        String text = inputText.getText().toString().trim();
        if (text.isEmpty()) {
            toast("متنی برای ترجمه وجود ندارد");
            return;
        }
        showLoading(true, "در حال تشخیص زبان...");

        languageIdentifier.identifyLanguage(text)
                .addOnSuccessListener(lang -> {
                    lastDetectedLang = lang.equals("fa") ? "fa" : "en";
                    langLabel.setText(lastDetectedLang.equals("fa")
                            ? "فارسی ← → انگلیسی"
                            : "انگلیسی ← → فارسی");
                    Translator t = lastDetectedLang.equals("fa") ? translatorFaEn : translatorEnFa;
                    statusText.setText("در حال دانلود مدل ترجمه...");
                    downloadModelIfNeeded(t, () -> translateWith(t, text));
                })
                .addOnFailureListener(e -> {
                    showLoading(false, "خطا در تشخیص زبان");
                });
    }

    private void translateWith(Translator translator, String text) {
        showLoading(true, "در حال ترجمه...");
        translator.translate(text)
                .addOnSuccessListener(result -> {
                    showLoading(false, "ترجمه شد ✓");
                    resultText.setText(result);
                })
                .addOnFailureListener(e -> {
                    showLoading(false, "خطا در ترجمه: " + e.getMessage());
                });
    }

    private void downloadModelIfNeeded(Translator translator, Runnable onReady) {
        DownloadConditions conditions = new DownloadConditions.Builder().build();
        translator.downloadModelIfNeeded(conditions)
                .addOnSuccessListener(v -> onReady.run())
                .addOnFailureListener(e -> showLoading(false, "خطا در دانلود مدل"));
    }

    // ============================================================
    // Image from gallery
    // ============================================================
    private void pickImageFromGallery() {
        Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        startActivityForResult(intent, REQ_IMAGE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMAGE && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                try {
                    Bitmap bmp = MediaStore.Images.Media.getBitmap(getContentResolver(), uri);
                    lastImageBitmap = bmp;
                    imagePreview.setImageBitmap(bmp);
                    statusText.setText("تصویر آماده‌ست — دکمه‌ی ترجمه‌ی تصویر رو بزن");
                } catch (Exception e) {
                    toast("خطا در خواندن تصویر");
                }
            }
        }
    }

    private void translateCurrentImage() {
        if (lastImageBitmap == null) {
            toast("اول یک تصویر انتخاب کن");
            return;
        }
        showLoading(true, "در حال شناسایی متن...");
        InputImage image = InputImage.fromBitmap(lastImageBitmap, 0);

        textRecognizer.process(image)
                .addOnSuccessListener(text -> {
                    String allText = text.getText().trim();
                    if (allText.isEmpty()) {
                        showLoading(false, "متنی در تصویر پیدا نشد");
                        return;
                    }
                    resultText.setText("📝 متن شناسایی‌شده:\n" + allText);
                    statusText.setText("در حال تشخیص زبان...");
                    detectAndTranslateForImage(allText, text);
                })
                .addOnFailureListener(e -> {
                    showLoading(false, "خطا در OCR: " + e.getMessage());
                });
    }

    private void detectAndTranslateForImage(String text, Text recognizedText) {
        languageIdentifier.identifyLanguage(text)
                .addOnSuccessListener(lang -> {
                    lastDetectedLang = lang.equals("fa") ? "fa" : "en";
                    Translator t = lastDetectedLang.equals("fa") ? translatorFaEn : translatorEnFa;
                    downloadModelIfNeeded(t, () -> {
                        t.translate(text)
                                .addOnSuccessListener(translated -> {
                                    renderTranslatedOverlay(recognizedText, translated);
                                    showLoading(false, "ترجمه شد ✓");
                                })
                                .addOnFailureListener(e ->
                                        showLoading(false, "خطا در ترجمه"));
                    });
                })
                .addOnFailureListener(e ->
                        showLoading(false, "خطا در تشخیص زبان"));
    }

    // ============================================================
    // Overlay: draw translated text on image
    // ============================================================
    private void renderTranslatedOverlay(Text recognizedText, String translatedAll) {
        Bitmap src = lastImageBitmap;
        if (src == null) return;
        Bitmap out = src.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(out);

        // Get blocks
        List<Text.TextBlock> blocks = recognizedText.getTextBlocks();
        String[] translatedLines = translatedAll.split("\n");

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.BLACK);
        textPaint.setTextSize(dp(14));

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(0xEEFFFFFF);

        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setColor(0xFF22D3EE);
        borderPaint.setStrokeWidth(dp(1));

        int lineIdx = 0;
        for (Text.TextBlock block : blocks) {
            Rect blockBox = block.getBoundingBox();
            if (blockBox == null) continue;
            String translatedBlock = (lineIdx < translatedLines.length)
                    ? translatedLines[lineIdx] : block.getText();
            lineIdx++;

            RectF rectF = new RectF(blockBox);
            // draw background
            canvas.drawRect(rectF, bgPaint);
            // draw border
            canvas.drawRect(rectF, borderPaint);

            // fit text inside rect
            float boxW = rectF.width();
            float boxH = rectF.height();
            float textSize = dp(12);
            textPaint.setTextSize(textSize);
            while (textSize > 6) {
                textPaint.setTextSize(textSize);
                if (textPaint.measureText(translatedBlock) <= boxW) break;
                textSize -= 1;
            }
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(translatedBlock,
                    rectF.centerX(),
                    rectF.centerY() + (textSize / 3f),
                    textPaint);
        }

        lastTranslatedBitmap = out;
        imagePreview.setImageBitmap(out);
        resultText.setText("📝 متن ترجمه‌شده:\n" + translatedAll);
        statusText.setText("تصویر ترجمه‌شده نمایش داده شد ✓");
    }

    // ============================================================
    // Camera
    // ============================================================
    private void startCamera() {
        if (isCameraRunning) return;
        ListenableFuture<ProcessCameraProvider> future =
                ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                bindCameraUseCases();
                isCameraRunning = true;
            } catch (Exception e) {
                toast("خطا در راه‌اندازی دوربین");
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindCameraUseCases() {
        if (cameraProvider == null) return;
        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(cameraPreview.getSurfaceProvider());

        imageCapture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build();

        try {
            cameraProvider.unbindAll();
            cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                    preview, imageCapture);
        } catch (Exception e) {
            toast("خطا در اتصال دوربین");
        }
    }

    private void stopCamera() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
            isCameraRunning = false;
        }
    }

    private void captureAndTranslate() {
        if (imageCapture == null) {
            toast("دوربین آماده نیست");
            return;
        }
        showLoading(true, "در حال عکاسی...");
        imageCapture.takePicture(ContextCompat.getMainExecutor(this),
                new ImageCapture.OnImageCapturedCallback() {
                    @Override
                    public void onCaptureSuccess(@NonNull ImageProxy image) {
                        Bitmap bmp = imageProxyToBitmap(image);
                        image.close();
                        if (bmp == null) {
                            showLoading(false, "خطا در پردازش تصویر");
                            return;
                        }
                        lastImageBitmap = bmp;
                        imagePreview.setImageBitmap(bmp);
                        switchMode(1);
                        translateCurrentImage();
                    }

                    @Override
                    public void onError(@NonNull ImageCaptureException e) {
                        showLoading(false, "خطا در عکاسی: " + e.getMessage());
                    }
                });
    }

    private Bitmap imageProxyToBitmap(ImageProxy image) {
        try {
            Bitmap bmp = image.toBitmap();
            // Rotate if needed
            int rotation = image.getImageInfo().getRotationDegrees();
            if (rotation != 0) {
                Matrix m = new Matrix();
                m.postRotate(rotation);
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            }
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopCamera();
        if (cameraExecutor != null) cameraExecutor.shutdown();
        if (textRecognizer != null) textRecognizer.close();
        if (languageIdentifier != null) languageIdentifier.close();
        if (translatorEnFa != null) translatorEnFa.close();
        if (translatorFaEn != null) translatorFaEn.close();
    }

    // ============================================================
    // Helpers
    // ============================================================
    private void showLoading(boolean show, String msg) {
        progressBar.setVisibility(show ? View.VISIBLE : View.GONE);
        statusText.setText(msg);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}