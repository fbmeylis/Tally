package app.tally.wallet;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** Quick add widget: the balance, the last people and accounts. All drawing and tap handling lives in HasapWidget. */
public class HasapWidgetBar extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        HasapWidget.updateAll(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        HasapWidget.updateAll(context);
    }
}
