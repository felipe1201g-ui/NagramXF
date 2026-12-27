package org.telegram.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Calculator-style local privacy gate. The user's code is configured on-device. */
public final class CalculatorGateDialog extends Dialog {
    private final Activity owner;
    private final Runnable accepted;
    private final SharedPreferences prefs;
    private TextView display, hint;
    private Dialog historyDialog;
    private static final int HISTORY_LIMIT = 100;
    private LinearLayout scientificRow;
    private final java.util.ArrayList<String> history = new java.util.ArrayList<>();
    private boolean scientificExpanded;
    private boolean lastWasResult;
    private String expression = "", firstPin = "";
    private boolean dark;
    private android.app.AlertDialog changePinDialog;
    private int surface, digitColor, operatorColor, equalColor, textColor, onAccent;

    public CalculatorGateDialog(Activity owner, Runnable accepted) {
        super(owner, android.R.style.Theme_Material_Light_NoActionBar);
        this.owner = owner;
        this.accepted = accepted;
        prefs = owner.getSharedPreferences("calculator_lock", Activity.MODE_PRIVATE);
        loadHistory();
        setCancelable(false);
        setCanceledOnTouchOutside(false);
    }

    private int dp(float n) {
        return Math.round(n * owner.getResources().getDisplayMetrics().density);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        dark = (owner.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        surface = dark ? 0xff121414 : 0xfffafcfa;
        digitColor = dark ? 0xff343535 : 0xffedf0ed;
        operatorColor = dark ? 0xff3f4949 : 0xffdce8e8;
        equalColor = dark ? 0xffb1cccd : 0xff45666a;
        textColor = dark ? 0xffe3e2e2 : 0xff202625;
        onAccent = dark ? 0xff1b3436 : Color.WHITE;
        LinearLayout root = new LinearLayout(owner);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(4), dp(12), dp(1), 0);
        root.setBackgroundColor(surface);

        LinearLayout toolbar = new LinearLayout(owner);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageButton historyButton = iconButton("history", "Histórico");
        toolbar.addView(historyButton, new LinearLayout.LayoutParams(dp(44), dp(52)));
        historyButton.setOnClickListener(v -> showHistory());
        android.view.View toolbarSpace = new android.view.View(owner);
        toolbar.addView(toolbarSpace, new LinearLayout.LayoutParams(0, 1, 1));
        android.widget.ImageButton menu = iconButton("menu", "Mais opções");
        toolbar.addView(menu, new LinearLayout.LayoutParams(dp(40), dp(52)));
        menu.setOnClickListener(v -> {
            android.widget.PopupMenu popup = new android.widget.PopupMenu(owner, menu);
            popup.getMenu().add("Histórico");
            popup.getMenu().add("Limpar histórico");
            popup.setOnMenuItemClickListener(item -> {
                if ("Histórico".contentEquals(item.getTitle())) showHistory();
                else clearHistory();
                return true;
            });
            popup.show();
        });
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(56)));

        LinearLayout screen = new LinearLayout(owner);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setGravity(Gravity.CENTER_VERTICAL);
        screen.setPadding(dp(12), 0, dp(12), dp(8));
        root.addView(screen, new LinearLayout.LayoutParams(-1, 0, 1));
        hint = new TextView(owner);
        hint.setTextColor(textColor);
        hint.setTextSize(14);
        hint.setGravity(Gravity.END | Gravity.BOTTOM);
        screen.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        display = new TextView(owner);
        display.setTextColor(textColor);
        display.setTextSize(48);
        display.setMaxLines(3);
        display.setGravity(Gravity.END | Gravity.BOTTOM);
        screen.addView(display, new LinearLayout.LayoutParams(-1, -2));

        android.widget.ImageButton expand = iconButton("expand", "Teclado científico");
        root.addView(expand, new LinearLayout.LayoutParams(dp(40), dp(40)));
        expand.setOnClickListener(v -> {
            scientificExpanded = !scientificExpanded;
            scientificRow.setVisibility(scientificExpanded ? android.view.View.VISIBLE : android.view.View.GONE);
        });

        LinearLayout keypad = new LinearLayout(owner);
        keypad.setOrientation(LinearLayout.VERTICAL);
        // The reference has five large rounded rows occupying the lower half.
        int availableHeight = owner.getResources().getDisplayMetrics().heightPixels;
        int rowHeight = Math.max(dp(46), Math.min(dp(105), (int)(availableHeight * 0.098f)));
        scientificRow = addKeyRow(keypad, new String[]{"√", "π", "^", "!"}, dp(50));
        scientificRow.setVisibility(android.view.View.GONE);
        for (String[] labels : new String[][]{
                {"AC", "( )", "%", "÷"}, {"7", "8", "9", "×"},
                {"4", "5", "6", "−"}, {"1", "2", "3", "+"},
                {"0", ",", "⌫", "="}}) {
            addKeyRow(keypad, labels, rowHeight);
        }
        root.addView(keypad, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        applySystemBarInsets(root, getWindow(), dp(4), dp(12), dp(1));
        Window w = getWindow();
        if (w != null) {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            w.setStatusBarColor(surface);
            w.setNavigationBarColor(surface);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            if (Build.VERSION.SDK_INT >= 26) {
                w.getDecorView().setSystemUiVisibility(dark ? 0 :
                    android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
        }
        reset();
    }

    private Button toolbarButton(String label, String description) {
        Button b = new Button(owner);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(19);
        b.setTextColor(textColor);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setStateListAnimator(null);
        b.setPadding(0, 0, 0, 0);
        b.setContentDescription(description);
        return b;
    }

    private LinearLayout addKeyRow(LinearLayout keypad, String[] labels, int height) {
        LinearLayout row = new LinearLayout(owner);
        row.setOrientation(LinearLayout.HORIZONTAL);
        keypad.addView(row, new LinearLayout.LayoutParams(-1, height));
        for (String label : labels) {
            Button button = new Button(owner);
            button.setAllCaps(false);
            button.setText(label);
            button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Math.min(height * 0.49f, dp(48)));
            button.setPadding(0, 0, 0, 0);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(0);
            button.setMinimumHeight(0);
            button.setStateListAnimator(null);
            button.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
            boolean number = label.matches("[0-9,]") || "⌫".equals(label);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor("=".equals(label) ? equalColor : number ? digitColor : "AC".equals(label) && dark ? 0xff394a4b : operatorColor);
            shape.setCornerRadius(height / 2f);
            button.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x33777777), shape, null));
            button.setTextColor("=".equals(label) ? onAccent : number ? textColor : dark ? ("AC".equals(label) ? 0xffd4e6e7 : 0xffdae4e5) : textColor);
            if ("⌫".equals(label)) {
                button.setText("");
                button.setContentDescription("Apagar último dígito");
                button.setForeground(new CalcIcon("backspace", textColor, Math.round(height * 0.45f)));
                button.setOnLongClickListener(v -> { expression = ""; lastWasResult = false; refresh(); return true; });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            lp.setMargins(dp(1), dp(1), dp(1), dp(1));
            row.addView(button, lp);
            button.setOnClickListener(v -> press(label));
            if ("AC".equals(label)) button.setOnLongClickListener(v -> {
                if (configured()) showChangePin();
                return true;
            });
        }
        return row;
    }

    private android.widget.ImageButton iconButton(String type, String description) {
        android.widget.ImageButton b = new android.widget.ImageButton(owner);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setPadding(0, 0, 0, 0);
        b.setImageDrawable(new CalcIcon(type, textColor, dp(22)));
        b.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        b.setContentDescription(description);
        return b;
    }

    private static final class CalcIcon extends android.graphics.drawable.Drawable {
        private final String type;
        private final int size;
        private final android.graphics.Paint paint = new android.graphics.Paint(3);
        CalcIcon(String type, int color, int size) {
            this.type = type;
            this.size = size;
            paint.setColor(color);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float side = Math.min(size, Math.min(b.width(), b.height()));
            c.save();
            c.translate(b.exactCenterX() - side / 2, b.exactCenterY() - side / 2);
            c.scale(side / 24, side / 24);
            android.graphics.Path p = new android.graphics.Path();
            if ("history".equals(type)) {
                c.drawArc(4, 4, 20, 20, 205, 310, false, paint);
                p.moveTo(3, 4); p.lineTo(3, 10); p.lineTo(9, 10);
                p.moveTo(12, 7); p.lineTo(12, 12); p.lineTo(15, 14);
            } else if ("menu".equals(type)) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                for (int y = 5; y <= 19; y += 7) c.drawCircle(12, y, 1.6f, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
            } else if ("expand".equals(type)) {
                p.moveTo(9, 7); p.lineTo(4, 12); p.lineTo(9, 17);
                p.moveTo(15, 7); p.lineTo(20, 12); p.lineTo(15, 17);
            } else {
                p.moveTo(8, 4); p.lineTo(22, 4); p.lineTo(22, 20); p.lineTo(8, 20); p.lineTo(1, 12); p.close();
                p.moveTo(12, 8); p.lineTo(19, 16); p.moveTo(19, 8); p.lineTo(12, 16);
            }
            c.drawPath(p, paint);
            c.restore();
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { paint.setColorFilter(f); invalidateSelf(); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void loadHistory() {
        try {
            org.json.JSONArray a = new org.json.JSONArray(prefs.getString("calculation_history", "[]"));
            for (int i = 0; i < Math.min(a.length(), HISTORY_LIMIT); i++) {
                String entry = a.optString(i, "");
                if (!entry.isEmpty()) history.add(entry);
            }
        } catch (org.json.JSONException ignored) { history.clear(); }
    }

    private void persistHistory() {
        prefs.edit().putString("calculation_history", new org.json.JSONArray(history).toString()).apply();
    }

    private void clearHistory() {
        new android.app.AlertDialog.Builder(owner, dark ? android.R.style.Theme_Material_Dialog_Alert :
                android.R.style.Theme_Material_Light_Dialog_Alert)
            .setMessage("Limpar todo o histórico?")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Limpar", (d, w) -> {
                history.clear();
                persistHistory();
                if (historyDialog != null) historyDialog.dismiss();
            }).show();
    }

    private void showHistory() {
        if (historyDialog != null && historyDialog.isShowing()) return;
        Dialog dialog = new Dialog(owner, android.R.style.Theme_Material_Light_NoActionBar);
        historyDialog = dialog;
        dialog.setOnDismissListener(d -> { if (historyDialog == dialog) historyDialog = null; });
        LinearLayout root = new LinearLayout(owner);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(surface);
        root.setPadding(0, dp(8), 0, 0);
        LinearLayout bar = new LinearLayout(owner);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = toolbarButton("‹", "Voltar");
        back.setOnClickListener(v -> dialog.dismiss());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(56)));
        TextView title = new TextView(owner);
        title.setText("Histórico");
        title.setTextColor(textColor);
        title.setTextSize(22);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton more = iconButton("menu", "Mais opções");
        bar.addView(more, new LinearLayout.LayoutParams(dp(48), dp(56)));
        more.setOnClickListener(v -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(owner, more);
            menu.getMenu().add("Limpar histórico");
            menu.setOnMenuItemClickListener(item -> { clearHistory(); return true; });
            menu.show();
        });
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(56)));
        android.widget.ScrollView scroll = new android.widget.ScrollView(owner);
        LinearLayout rows = new LinearLayout(owner);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows, new android.widget.ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (history.isEmpty()) {
            TextView empty = new TextView(owner);
            empty.setText("Nenhum cálculo anterior");
            empty.setTextColor(textColor);
            empty.setTextSize(16);
            empty.setGravity(Gravity.CENTER);
            rows.addView(empty, new LinearLayout.LayoutParams(-1, dp(100)));
        }
        for (String entry : history) {
            int split = entry.lastIndexOf("\n");
            String result = split >= 0 ? entry.substring(split + 1) : entry;
            String original = split >= 0 ? entry.substring(0, split) : "";
            LinearLayout row = new LinearLayout(owner);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(20), dp(14), dp(20), dp(14));
            TextView expr = new TextView(owner);
            expr.setText(original);
            expr.setTextSize(18);
            expr.setTextColor(textColor);
            expr.setGravity(Gravity.END);
            row.addView(expr, new LinearLayout.LayoutParams(-1, -2));
            TextView value = new TextView(owner);
            value.setText(result);
            value.setTextSize(32);
            value.setTextColor(dark ? equalColor : onAccent == Color.WHITE ? 0xff45666a : textColor);
            value.setGravity(Gravity.END);
            row.addView(value, new LinearLayout.LayoutParams(-1, -2));
            row.setOnClickListener(v -> {
                expression = result;
                lastWasResult = true;
                refresh();
                dialog.dismiss();
            });
            rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        dialog.setContentView(root);
        dialog.show();
        applySystemBarInsets(root, dialog.getWindow(), 0, dp(8), 0);
        Window w = dialog.getWindow();
        if (w != null) {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            w.setStatusBarColor(surface);
            w.setNavigationBarColor(surface);
            w.setLayout(-1, -1);
            w.getDecorView().setSystemUiVisibility(dark ? 0 :
                android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    /** Keep the toolbar and keypad inside the system-bar and cutout safe area. */
    private void applySystemBarInsets(android.view.View root, Window window, int left, int top, int right) {
        if (window == null || Build.VERSION.SDK_INT < 30) return;
        window.setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets safe = insets.getInsetsIgnoringVisibility(
                    android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(left + safe.left, top + safe.top, right + safe.right, safe.bottom);
            return android.view.WindowInsets.CONSUMED;
        });
        root.requestApplyInsets();
    }

    @Override protected void onStart() {
        super.onStart();
        if (getWindow() != null) getWindow().setLayout(-1, -1);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            owner.moveTaskToBack(true);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private boolean configured() {
        return prefs.contains("salt") && prefs.contains("hash");
    }

    public void reset() {
        if (historyDialog != null) historyDialog.dismiss();
        if (changePinDialog != null) {
            changePinDialog.dismiss();
            changePinDialog = null;
        }
        expression = "";
        firstPin = "";
        lastWasResult = false;
        if (hint != null) hint.setText(configured() ? "" :
                "Primeiro acesso: escolha um código de 6 a 12 números e toque em =");
        refresh();
    }

    private void refresh() {
        if (display != null) display.setText(expression.isEmpty() ? "│" : expression);
    }

    private byte[] hash(String pin, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, 120000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private String encode(byte[] data) {
        return android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP);
    }

    private byte[] decode(String s) {
        return android.util.Base64.decode(s, android.util.Base64.NO_WRAP);
    }

    private boolean setPin(String pin) {
        try {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            return prefs.edit().putString("salt", encode(salt))
                    .putString("hash", encode(hash(pin, salt))).commit();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean verifyPin(String pin) {
        if (System.currentTimeMillis() < prefs.getLong("retryAt", 0)) return false;
        try {
            byte[] salt = decode(prefs.getString("salt", ""));
            byte[] expected = decode(prefs.getString("hash", ""));
            boolean match = MessageDigest.isEqual(expected, hash(pin, salt));
            if (match) {
                prefs.edit().remove("tries").remove("retryAt").apply();
            } else {
                int tries = prefs.getInt("tries", 0) + 1;
                SharedPreferences.Editor edit = prefs.edit().putInt("tries", tries);
                if (tries >= 5) edit.putInt("tries", 0).putLong("retryAt", System.currentTimeMillis() + 30000);
                edit.apply();
            }
            return match;
        } catch (Exception e) {
            return false;
        }
    }

    private android.widget.EditText pinField(String hintText) {
        android.widget.EditText field = new android.widget.EditText(owner);
        field.setHint(hintText);
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER |
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setFilters(new android.text.InputFilter[] {
                new android.text.InputFilter.LengthFilter(12)
        });
        field.setSaveEnabled(false);
        return field;
    }

    private void showChangePin() {
        if (!configured() || changePinDialog != null) return;
        LinearLayout fields = new LinearLayout(owner);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(24), dp(8), dp(24), dp(8));
        android.widget.EditText current = pinField("Código atual");
        android.widget.EditText next = pinField("Novo código (6 a 12 números)");
        android.widget.EditText confirm = pinField("Confirme o novo código");
        fields.addView(current);
        fields.addView(next);
        fields.addView(confirm);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(owner)
                .setTitle("Alterar código")
                .setView(fields)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Salvar", null)
                .create();
        changePinDialog = dialog;
        dialog.setOnDismissListener(d -> {
            current.setText("");
            next.setText("");
            confirm.setText("");
            if (changePinDialog == dialog) changePinDialog = null;
        });
        if (dialog.getWindow() != null) dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String oldPin = current.getText().toString();
            String newPin = next.getText().toString();
            if (!newPin.matches("[0-9]{6,12}")) {
                next.setError("Use de 6 a 12 números");
                return;
            }
            if (!newPin.equals(confirm.getText().toString())) {
                confirm.setError("Os códigos não coincidem");
                return;
            }
            if (!oldPin.matches("[0-9]{6,12}") || !verifyPin(oldPin)) {
                current.setError("Código incorreto ou aguarde 30 segundos");
                return;
            }
            if (!setPin(newPin)) {
                next.setError("Não foi possível salvar");
                return;
            }
            dialog.dismiss();
            reset();
            android.widget.Toast.makeText(owner, "Código atualizado", android.widget.Toast.LENGTH_SHORT).show();
        });
    }

    private void press(String key) {
        if ("AC".equals(key)) {
            expression = "";
            lastWasResult = false;
        } else if ("⌫".equals(key)) {
            if (!expression.isEmpty()) expression = expression.substring(0, expression.length() - 1);
        } else if ("=".equals(key)) {
            if (!configured()) {
                if (!expression.matches("[0-9]{6,12}")) {
                    hint.setText("Escolha de 6 a 12 números");
                } else if (firstPin.isEmpty()) {
                    firstPin = expression;
                    hint.setText("Digite o mesmo código novamente e toque em =");
                } else if (firstPin.equals(expression) && setPin(expression)) {
                    reset();
                    dismiss();
                    accepted.run();
                    return;
                } else {
                    firstPin = "";
                    hint.setText("Não foi possível confirmar. Escolha o código novamente.");
                }
                expression = "";
            } else if (expression.matches("[0-9]{6,12}") && verifyPin(expression)) {
                reset();
                dismiss();
                accepted.run();
                return;
            } else {
                try {
                    String original = expression;
                    double result = new Parser(expression).evaluate();
                    if (Double.isNaN(result) || Double.isInfinite(result)) throw new ArithmeticException();
                    expression = BigDecimal.valueOf(result).stripTrailingZeros().toPlainString().replace('.', ',');
                    // A mistyped access code must not be retained in calculator history.
                    if (!original.matches("[0-9]{6,12}") && !original.isEmpty()) {
                        history.add(0, original + " =\n" + expression);
                        while (history.size() > HISTORY_LIMIT) history.remove(history.size() - 1);
                        persistHistory();
                    }
                    lastWasResult = true;
                } catch (RuntimeException e) {
                    expression = "Erro";
                }
            }
        } else if (expression.length() < 100) {
            if ("Erro".equals(expression) || (lastWasResult && key.matches("[0-9,]"))) expression = "";
            lastWasResult = false;
            if ("( )".equals(key)) {
                long opens = expression.chars().filter(c -> c == '(').count();
                long closes = expression.chars().filter(c -> c == ')').count();
                boolean needsOperand = expression.isEmpty() || "+−×÷(^".indexOf(expression.charAt(expression.length() - 1)) >= 0;
                if (!needsOperand && opens > closes) expression += ")";
                else if (needsOperand) expression += "(";
                else expression += "×(";
            } else expression += key;
        }
        refresh();
    }

    private static final class Parser {
        private final String s;
        private int p;
        Parser(String expression) { s = expression.replace(',', '.').replace('−', '-').replace('×', '*').replace('÷', '/'); }
        private boolean eat(char c) {
            if (p < s.length() && s.charAt(p) == c) { p++; return true; }
            return false;
        }
        double evaluate() {
            double x = sum();
            if (p != s.length()) throw new IllegalArgumentException();
            return x;
        }
        double sum() {
            double x = product();
            while (true) {
                if (eat('+')) x += product();
                else if (eat('-')) x -= product();
                else return x;
            }
        }
        double product() {
            double x = unary();
            while (true) {
                if (eat('*')) x *= unary();
                else if (eat('/')) x /= unary();
                else return x;
            }
        }
        double unary() {
            if (eat('+')) return unary();
            if (eat('-')) return -unary();
            double x = primary();
            while (true) {
                if (eat('%')) x /= 100;
                else if (eat('!')) {
                    if (x < 0 || x > 170 || x != Math.floor(x)) throw new ArithmeticException();
                    double fact = 1;
                    for (int i = 2; i <= (int)x; i++) fact *= i;
                    x = fact;
                } else break;
            }
            if (eat('^')) x = Math.pow(x, unary());
            return x;
        }
        double primary() {
            if (eat('√')) return Math.sqrt(unary());
            if (eat('π')) return Math.PI;
            if (eat('(')) {
                double x = sum();
                if (!eat(')')) throw new IllegalArgumentException();
                return x;
            }
            int start = p;
            while (p < s.length() && (Character.isDigit(s.charAt(p)) || s.charAt(p) == '.')) p++;
            if (start == p) throw new IllegalArgumentException();
            return Double.parseDouble(s.substring(start, p));
        }
    }
}
