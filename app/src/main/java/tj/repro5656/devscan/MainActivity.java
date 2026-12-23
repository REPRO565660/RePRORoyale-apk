package tj.repro5656.devscan;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final int REQ_CAM = 1, REQ_PICK = 2;
    private static final int BG = 0xFF0E1A2B, CARD = 0xFF16273F, ACC = 0xFF2EC4B6,
            TXT = 0xFFE8EEF5, SUB = 0xFFB9C8DA, AMB = 0xFFF5B544;

    private boolean tg = false;
    private Uri photoUri;
    private final List<Runnable> stack = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        go(this::home);
    }

    // ---------- навигация ----------
    private void go(Runnable screen) {
        stack.add(screen);
        screen.run();
    }

    @Override
    public void onBackPressed() {
        if (stack.size() > 1) {
            stack.remove(stack.size() - 1);
            stack.get(stack.size() - 1).run();
        } else {
            super.onBackPressed();
        }
    }

    // ---------- помощники интерфейса ----------
    private String s(String ru, String tj) { return tg ? tj : ru; }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private LinearLayout page() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(22), dp(48), dp(22), dp(32));
        sv.addView(c);
        setContentView(sv);
        return c;
    }

    private TextView tv(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        t.setLayoutParams(p);
        return t;
    }

    private Button btn(String text, int bg, int fg, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(fg);
        b.setBackground(round(bg, 28));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(58));
        p.topMargin = dp(12);
        b.setLayoutParams(p);
        return b;
    }

    private TextView card(String title, String body) {
        TextView t = new TextView(this);
        t.setText(title + "\n" + body);
        t.setTextSize(16);
        t.setTextColor(TXT);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(dp(18), dp(16), dp(18), dp(16));
        t.setBackground(round(CARD, 18));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(14);
        t.setLayoutParams(p);
        return t;
    }

    // ---------- экраны ----------
    private void home() {
        LinearLayout c = page();
        c.addView(tv(s("Скан инструкций", "Скан дастурҳо"), 30, TXT, true));
        c.addView(tv(s("Сфотографируйте камеру видеонаблюдения или домофон, и приложение покажет короткую инструкцию: подключение, пароль, сброс, сеть.",
                "Камераи назорат ё домофонро акс гиред, ва барнома дастури кӯтоҳро нишон медиҳад: пайвастшавӣ, рамз, барқарорсозӣ, шабака."), 16, SUB, false));
        c.addView(btn(s("Сфотографировать устройство", "Дастгоҳро акс гирифтан"), ACC, BG, v -> takePhoto()));
        c.addView(btn(s("Выбрать фото из галереи", "Аксро аз галерея интихоб кунед"), CARD, TXT, v -> pickPhoto()));
        c.addView(btn(s("Выбрать марку вручную", "Маркаро дастӣ интихоб кунед"), CARD, TXT, v -> go(this::list)));
        c.addView(btn(tg ? "Русский язык" : "Забони тоҷикӣ", CARD, AMB, v -> { tg = !tg; stack.set(stack.size() - 1, this::home); home(); }));
        c.addView(btn(s("О приложении", "Дар бораи барнома"), CARD, SUB, v -> go(this::about)));
    }

    private void list() {
        LinearLayout c = page();
        c.addView(tv(s("Выберите марку", "Маркаро интихоб кунед"), 26, TXT, true));
        for (Catalog.Brand b : Catalog.ALL) {
            final String id = b.id;
            c.addView(btn(b.name, CARD, TXT, v -> go(() -> instruction(id))));
        }
    }

    private void instruction(String id) {
        Catalog.Brand b = Catalog.byId(id);
        int i = tg ? 1 : 0;
        LinearLayout c = page();
        c.addView(tv(b.name, 26, TXT, true));
        c.addView(card(s("Сеть", "Шабака"), b.net[i]));
        c.addView(card(s("Подключение", "Пайвастшавӣ"), b.con[i]));
        c.addView(card(s("Пароль", "Рамз"), b.pw[i]));
        c.addView(card(s("Сброс", "Барқарорсозӣ"), b.rs[i]));
        c.addView(tv(s("Значения примерные: у разных моделей и прошивок они могут отличаться. Сверяйтесь с наклейкой и инструкцией вашего устройства. Приложение не хранит ваши пароли.",
                "Қиматҳо тақрибианд: дар моделҳо ва прошивкаҳои гуногун фарқ карда метавонанд. Бо ёддошт ва дастури дастгоҳи худ мутобиқ кунед. Барнома рамзҳои шуморо нигоҳ намедорад."), 14, SUB, false));
        c.addView(btn(s("Спросить у Claude", "Аз Claude пурсед"), AMB, BG, v -> openClaude()));
    }

    private void about() {
        LinearLayout c = page();
        c.addView(tv(s("О приложении", "Дар бораи барнома"), 26, TXT, true));
        c.addView(card(s("Скан инструкций", "Скан дастурҳо"),
                s("Автор: REPRO5656\nВерсия 1.0\n\nВстроенный каталог инструкций для камер видеонаблюдения и домофонов. Работает без интернета. Фото читается на самом телефоне и никуда не отправляется.",
                  "Муаллиф: REPRO5656\nНусха 1.0\n\nКаталоги дастурҳои дохилӣ барои камераҳои назорат ва домофонҳо. Бе интернет кор мекунад. Акс дар худи телефон хонда мешавад ва ба ҷое фиристода намешавад.")));
    }

    private void openClaude() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai")));
        } catch (Exception e) {
            Toast.makeText(this, "claude.ai", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- фото ----------
    private void takePhoto() {
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, "devscan_" + System.currentTimeMillis() + ".jpg");
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DevScan");
            photoUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
            startActivityForResult(i, REQ_CAM);
        } catch (Exception e) {
            Toast.makeText(this, s("Камера недоступна", "Камера дастнорас аст"), Toast.LENGTH_LONG).show();
        }
    }

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        startActivityForResult(i, REQ_PICK);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK) {
            if (req == REQ_CAM && photoUri != null) deletePhoto();
            return;
        }
        Uri u = null;
        if (req == REQ_CAM) u = photoUri;
        if (req == REQ_PICK && data != null) u = data.getData();
        if (u != null) recognize(u, req == REQ_CAM);
    }

    private void deletePhoto() {
        try {
            getContentResolver().delete(photoUri, null, null);
        } catch (Exception ignored) {
        }
        photoUri = null;
    }

    private Bitmap load(Uri u) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                BitmapFactory.decodeStream(in, null, o);
            }
            int side = Math.max(o.outWidth, o.outHeight);
            int sample = 1;
            while (side / sample > 2400) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap bm;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                bm = BitmapFactory.decodeStream(in, null, o2);
            }
            if (bm == null) return null;
            int deg = 0;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                ExifInterface ex = new ExifInterface(in);
                int ori = ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (ori == ExifInterface.ORIENTATION_ROTATE_90) deg = 90;
                else if (ori == ExifInterface.ORIENTATION_ROTATE_180) deg = 180;
                else if (ori == ExifInterface.ORIENTATION_ROTATE_270) deg = 270;
            } catch (Exception ignored) {
            }
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            }
            return bm;
        } catch (Exception e) {
            return null;
        }
    }

    private void recognize(Uri u, boolean fromCamera) {
        LinearLayout c = page();
        c.addView(tv(s("Читаю фото…", "Аксро мехонам…"), 24, TXT, true));
        final Bitmap bm = load(u);
        if (fromCamera) deletePhoto();
        if (bm == null) {
            showResult("", false);
            return;
        }
        TextRecognizer r = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        r.process(InputImage.fromBitmap(bm, 0))
                .addOnSuccessListener(t -> showResult(t.getText(), true))
                .addOnFailureListener(e -> showResult("", false));
    }

    private void showResult(String text, boolean ok) {
        stack.add(() -> { });
        LinearLayout c = page();
        stack.set(stack.size() - 1, () -> showResult(text, ok));
        List<Catalog.Brand> found = Catalog.match(text);
        if (found.isEmpty()) {
            c.addView(tv(s("Марку по фото определить не удалось", "Маркаро аз рӯи акс муайян карда нашуд"), 24, TXT, true));
            c.addView(tv(ok
                    ? s("Попробуйте сфотографировать наклейку с названием и моделью ближе и при хорошем свете, либо выберите марку вручную.",
                        "Ёддошти ному моделро наздиктар ва дар равшании хуб акс гиред ё маркаро дастӣ интихоб кунед.")
                    : s("Не удалось прочитать фото. Попробуйте ещё раз или выберите марку вручную.",
                        "Аксро хонда нашуд. Боз кӯшиш кунед ё маркаро дастӣ интихоб намоед."), 16, SUB, false));
        } else {
            c.addView(tv(s("Найдено по фото", "Аз рӯи акс ёфт шуд"), 24, TXT, true));
            for (Catalog.Brand b : found) {
                final String id = b.id;
                c.addView(btn(b.name, ACC, BG, v -> go(() -> instruction(id))));
            }
        }
        c.addView(btn(s("Выбрать марку вручную", "Маркаро дастӣ интихоб кунед"), CARD, TXT, v -> go(this::list)));
        c.addView(btn(s("На главный экран", "Ба саҳифаи асосӣ"), CARD, SUB, v -> {
            while (stack.size() > 1) stack.remove(stack.size() - 1);
            home();
        }));
    }
}
