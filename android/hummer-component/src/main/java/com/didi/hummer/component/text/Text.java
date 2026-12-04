package com.didi.hummer.component.text;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Html;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.didi.hummer.annotation.Component;
import com.didi.hummer.annotation.JsAttribute;
import com.didi.hummer.annotation.JsProperty;
import com.didi.hummer.context.HummerContext;
import com.didi.hummer.core.engine.JSValue;
import com.didi.hummer.core.util.HMGsonUtil;
import com.didi.hummer.render.component.view.HMBase;
import com.didi.hummer.render.style.HummerStyleUtils;
import com.didi.hummer.render.utility.RTLUtil;

@Component("Text")
public class Text extends HMBase<TextView> {

    private ColorStateList orgTextColors;
    private float orgTextSize;
    private Typeface orgTypeface;
    private String fontWeight;
    private String fontStyle;
    // 作者显式写的行高（px，相邻两行基线的距离）；-1 表示没写。字号变化后要按它重新设置（T20 增补，ADR-0017）。
    private int lineHeightPx = -1;

    // x轴定位
    private int xGravity = 0;
    // y轴定位
    private int yGravity = 0;

    public Text(HummerContext context, JSValue jsValue, String viewID) {
        super(context, jsValue, viewID);
    }

    @Override
    protected TextView createViewInstance(Context context) {
        return new TextView(context);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        orgTextColors = getView().getTextColors();
        orgTextSize = getView().getTextSize();
        setFontFamily(FontManager.DEFAULT_FONT_FAMILY);
        orgTypeface = getView().getTypeface();
        getView().setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        getView().setEllipsize(TextUtils.TruncateAt.END);
//        getView().setIncludeFontPadding(false);
        if (RTLUtil.isNeedRTL(getContext())) {
            getView().setTextDirection(View.TEXT_DIRECTION_RTL);
        }
    }

    private void requestLayout() {
        getYogaNode().dirty();
        getView().requestLayout();
    }

    private void setRowText(CharSequence text) {
        getView().setText(text);
        requestLayout();
    }

    @SuppressWarnings("deprecation")
    private Spanned fromHtml(String html) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY);
        } else {
            return Html.fromHtml(html);
        }
    }

    @JsProperty("text")
    private String text;

    public void setText(String text) {
        setRowText(text);
        getNode().setContent(text);
    }

    @JsProperty("richText")
    private Object richText;

    public void setRichText(Object richText) {
        if (richText instanceof String) {
            setText((String) richText);
            return;
        }
        RichTextHelper.generateRichText(this, richText, this::setRowText);
        getNode().setContent(HMGsonUtil.toJson(richText));
    }

    @Deprecated
    @JsProperty("formattedText")
    private String formattedText;

    public void setFormattedText(String formattedText) {
        setRowText(fromHtml(formattedText));
        getNode().setContent(formattedText);
    }

    @JsProperty("textCopyEnable")
    private boolean textCopyEnable;

    public void setTextCopyEnable(boolean textCopyEnable) {
        if (textCopyEnable) {
            getView().setOnLongClickListener(v -> {
                ClipboardManager clipboardManager = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clipData = ClipData.newPlainText("copyText", getView().getText());
                clipboardManager.setPrimaryClip(clipData);
                Toast toast = Toast.makeText(getContext(), null, Toast.LENGTH_SHORT);
                toast.setText("复制成功");
                toast.setGravity(Gravity.CENTER, 0, 0);
                toast.show();
                return false;
            });
        }
    }

    @JsAttribute("color")
    public void setColor(int color) {
        getView().setTextColor(color);
    }

    @JsAttribute("fontFamily")
    public void setFontFamily(String fontFamily) {
        if (TextUtils.isEmpty(fontFamily)) {
            return;
        }

        String[] fontArray = fontFamily.split(",");
        if (fontArray.length == 0) {
            return;
        }

        int style = Typeface.NORMAL;
        if (getView().getTypeface() != null) {
            style = getView().getTypeface().getStyle();
        }

        for (String font : fontArray) {
            Typeface typeface = FontManager.getInstance().getTypeface((HummerContext) getContext(), font.trim(), style);
            if (typeface != null) {
                getView().setTypeface(typeface);
                requestLayout();
                break;
            }
        }
    }

    @JsAttribute("fontSize")
    public void setFontSize(float fontSize) {
        getView().setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize);
        // 字号变了，作者写的行高要保持：先设行高再改字号、反过来，结果都一样（ADR-0017 增补）。
        applyLineHeight();
        requestLayout();
    }

    @JsAttribute("fontWeight")
    public void setFontWeight(String fontWeight) {
        if (TextUtils.isEmpty(fontWeight)) {
            return;
        }
        this.fontWeight = fontWeight.toLowerCase();
        processTextTypeface(this.fontWeight, this.fontStyle);
        requestLayout();
    }

    @JsAttribute("fontStyle")
    public void setFontStyle(String fontStyle) {
        if (TextUtils.isEmpty(fontStyle)) {
            return;
        }
        this.fontStyle = fontStyle.toLowerCase();
        processTextTypeface(this.fontWeight, this.fontStyle);
        requestLayout();
    }

    private void processTextTypeface(String fontWeight, String fontStyle) {
        if ("bold".equals(fontWeight) && "italic".equals(fontStyle)) {
            getView().setTypeface(getView().getTypeface(), Typeface.BOLD_ITALIC);
        } else if ("bold".equals(fontWeight)) {
            getView().setTypeface(getView().getTypeface(), Typeface.BOLD);
        } else if ("italic".equals(fontStyle)) {
            getView().setTypeface(getView().getTypeface(), Typeface.ITALIC);
        } else { // normal or other
            getView().setTypeface(null, Typeface.NORMAL);
        }
    }

    @JsAttribute("textAlign")
    public void setTextAlign(String textAlign) {
        if (TextUtils.isEmpty(textAlign)) {
            return;
        }
        switch (textAlign.toLowerCase()) {
            case "center":
                getView().setGravity(Gravity.CENTER);
                xGravity = Gravity.CENTER;
                break;
            case "left":
            default:
                getView().setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                xGravity = Gravity.START | Gravity.CENTER_VERTICAL;
                break;
            case "right":
                getView().setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                xGravity = Gravity.END | Gravity.CENTER_VERTICAL;
                break;
        }

        if (yGravity != 0) {
            getView().setGravity(xGravity | yGravity);
        }
    }

    @JsAttribute("textVerticalAlign")
    public void setTextVerticalAlign(String textVerticalAlign) {
        if (TextUtils.isEmpty(textVerticalAlign)) {
            return;
        }
        switch (textVerticalAlign.toLowerCase()) {
            case "center":
            default:
                getView().setGravity(Gravity.CENTER_VERTICAL);
                yGravity = Gravity.CENTER_VERTICAL;
                break;
            case "top":
                getView().setGravity(Gravity.TOP);
                yGravity = Gravity.TOP;
                break;
            case "bottom":
                getView().setGravity(Gravity.BOTTOM);
                yGravity = Gravity.BOTTOM;
                break;
        }

        if (xGravity != 0) {
            getView().setGravity(xGravity | yGravity);
        }
    }

    @JsAttribute("textDecoration")
    public void setTextDecoration(String textDecoration) {
        if (TextUtils.isEmpty(textDecoration)) {
            return;
        }
        switch (textDecoration.toLowerCase()) {
            case "underline":
                getView().getPaint().setFlags(Paint.UNDERLINE_TEXT_FLAG);
                break;
            case "line-through":
                getView().getPaint().setFlags(Paint.STRIKE_THRU_TEXT_FLAG);
                break;
            default:
                getView().getPaint().setFlags(0);
                break;
        }
    }

    @JsAttribute("textOverflow")
    public void setTextOverflow(String overflow) {
        if (TextUtils.isEmpty(overflow)) {
            return;
        }
        switch (overflow.toLowerCase()) {
            case "clip":
                getView().setEllipsize(null);
                break;
            case "ellipsis":
            default:
                getView().setEllipsize(TextUtils.TruncateAt.END);
                break;
        }
    }

    @JsAttribute("textLineClamp")
    public void setTextLineClamp(int lines) {
        getView().setSingleLine(lines == 1);
        getView().setMaxLines(lines > 0 ? lines : Integer.MAX_VALUE);
        requestLayout();
    }

    @JsAttribute("letterSpacing")
    public void setLetterSpacing(float letterSpacing) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getView().setLetterSpacing(letterSpacing);
            requestLayout();
        }
    }

    @JsAttribute("lineSpacingMulti")
    public void setLineSpacingMulti(float lineSpacingMulti) {
        // 作者改用倍数行距；字号变化时不再按 lineHeight 覆盖它。
        lineHeightPx = -1;
        getView().setLineSpacing(0, lineSpacingMulti);
        requestLayout();
    }

    /**
     * 行高（px）：相邻两行基线的距离，与 Web 的 lineHeight 同义（单位与 fontSize 相同，作者写数字时由样式转换 dp→px）。
     * Android 9（API 28）起直接用 TextView.setLineHeight；Android 8 用 setLineSpacing 补上“行高 − 字体高度”的差值，
     * 与 setLineHeight 内部算法相同。行高会记住，字号变化后重新设置。
     */
    @JsAttribute("lineHeight")
    public void setLineHeight(float lineHeight) {
        lineHeightPx = Math.round(lineHeight);
        applyLineHeight();
    }

    private void applyLineHeight() {
        if (lineHeightPx < 0) {
            return;
        }
        int fontHeight = getView().getPaint().getFontMetricsInt(null);
        if (lineHeightPx == fontHeight) {
            // setLineHeight 在“行高正好等于字体高度”时不清掉之前的行距，这里显式归零。
            getView().setLineSpacing(0, 1f);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getView().setLineHeight(lineHeightPx);
        } else {
            getView().setLineSpacing(lineSpacingExtraPx(lineHeightPx, fontHeight), 1f);
        }
        requestLayout();
    }

    /** 行高与字体高度之差（setLineSpacing 的额外行距）；Android 8 的补差值与 setLineHeight 内部相同。 */
    static int lineSpacingExtraPx(int lineHeightPx, int fontHeightPx) {
        return lineHeightPx - fontHeightPx;
    }

    @Override
    public void resetStyle() {
        super.resetStyle();
        getView().setTextColor(orgTextColors);
        getView().setTextSize(TypedValue.COMPLEX_UNIT_PX, orgTextSize);
        getView().setTypeface(orgTypeface);
        setTextAlign("left");
        setTextDecoration("none");
        setTextOverflow("ellipsis");
        setTextLineClamp(Integer.MAX_VALUE);
        // 行高与倍数行距都回到默认（单倍行距）。
        lineHeightPx = -1;
        getView().setLineSpacing(0, 1f);
        setLetterSpacing(0);
        setLetterSpacing(1);
    }

    @Override
    public boolean setStyle(String key, Object value) {
        switch (key) {
            case HummerStyleUtils.Hummer.COLOR:
                setColor((int) value);
                break;
            case HummerStyleUtils.Hummer.FONT_FAMILY:
                setFontFamily(String.valueOf(value));
                break;
            case HummerStyleUtils.Hummer.FONT_SIZE:
                setFontSize((float) value);
                break;
            case HummerStyleUtils.Hummer.FONT_WEIGHT:
                setFontWeight(String.valueOf(value));
                break;
            case HummerStyleUtils.Hummer.FONT_STYLE:
                setFontStyle(String.valueOf(value));
                break;
            case HummerStyleUtils.Hummer.TEXT_ALIGN:
                setTextAlign(String.valueOf(value));
                break;
            case HummerStyleUtils.Hummer.TEXT_DECORATION:
                setTextDecoration(String.valueOf(value));
                break;
            case HummerStyleUtils.Hummer.TEXT_OVERFLOW:
                setTextOverflow(String.valueOf(value));
                break;
            case HummerStyleUtils.Hummer.TEXT_LINE_CLAMP:
                setTextLineClamp((int) (float) value);
                break;
            case HummerStyleUtils.Hummer.LETTER_SPACING:
                setLetterSpacing((float) value);
                break;
            case HummerStyleUtils.Hummer.LINE_SPACING_MULTI:
                setLineSpacingMulti((float) value);
                break;
            case HummerStyleUtils.Hummer.LINE_HEIGHT:
                setLineHeight((float) value);
                break;
            case HummerStyleUtils.Hummer.TEXT_VERTICAL_ALIGN:
                setTextVerticalAlign(String.valueOf(value));
            default:
                return false;
        }
        return true;
    }
}
