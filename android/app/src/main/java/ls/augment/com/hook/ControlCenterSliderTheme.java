package ls.augment.com.hook;

import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import java.lang.ref.WeakReference;

/** Night contrast for Control Center glass. Percentage labels never own native colors. */
final class ControlCenterSliderTheme {
    private static final ColorStateList FILL=ColorStateList.valueOf(0xff555b63),INK=ColorStateList.valueOf(0xfff2f3f5);
    private ColorStateList originalFill,originalIcon,appliedIcon;
    private WeakReference<Drawable> drawable=new WeakReference<>(null);
    private boolean active;
    boolean dark;
    // Shared by the native foreground and its glass track, including in-place theme changes.
    static boolean isNight(View view){
        return (view.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    void refresh(SeekBar seek,View icon,boolean glass){
        dark=isNight(seek);
        if(!dark||!glass){restore(seek,icon);return;}
        Drawable current=seek.getProgressDrawable();
        if(!(current instanceof LayerDrawable)||((LayerDrawable)current).findDrawableByLayerId(android.R.id.background)==null
                ||((LayerDrawable)current).findDrawableByLayerId(android.R.id.progress)==null){restore(seek,icon);dark=false;return;}
        if(active&&current==drawable.get())return;
        // A ROM may replace the drawable and its tints while the panel is attached.
        ColorStateList fill=seek.getProgressTintList(),ink=iconTint(icon);
        if(!active||fill!=FILL)originalFill=fill;
        if(!active||ink!=appliedIcon)originalIcon=ink;
        drawable=new WeakReference<>(current);active=true;
        seek.setProgressTintList(FILL);
        if(icon instanceof ImageView){
            appliedIcon=INK;
            ((ImageView)icon).setImageTintList(appliedIcon);
        }
        else if(icon instanceof CompoundButton){
            TypedValue accent=new TypedValue();int color=0xff50c3cf;
            if(icon.getContext().getTheme().resolveAttribute(android.R.attr.colorAccent,accent,true)&&accent.type>=TypedValue.TYPE_FIRST_COLOR_INT&&accent.type<=TypedValue.TYPE_LAST_COLOR_INT)color=accent.data;
            appliedIcon=new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{color,INK.getDefaultColor()});
            icon.setBackgroundTintList(appliedIcon);
        }
    }
    private static ColorStateList iconTint(View icon){
        return icon instanceof ImageView?((ImageView)icon).getImageTintList():icon instanceof CompoundButton?icon.getBackgroundTintList():null;
    }
    void restore(SeekBar seek,View icon){
        if(!active)return;active=false;drawable.clear();
        // Leave newer OEM colors intact. The background layer belongs to the glass hook.
        if(seek!=null&&seek.getProgressTintList()==FILL)seek.setProgressTintList(originalFill);
        if(appliedIcon!=null&&iconTint(icon)==appliedIcon){
            if(icon instanceof ImageView)((ImageView)icon).setImageTintList(originalIcon);
            else if(icon instanceof CompoundButton)icon.setBackgroundTintList(originalIcon);
        }
        originalFill=originalIcon=appliedIcon=null;
    }
}
