package app.tally.wallet;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** Total widget: the People balance across one row. All drawing and tap handling lives in HasapWidget. */
public class HasapWidgetStrip extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        HasapWidget.updateAll(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        HasapWidget.updateAll(context);
    }
}
