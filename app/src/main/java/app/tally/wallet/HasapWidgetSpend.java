package app.tally.wallet;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** Spending widget: this month's expenses and where they went. All drawing and tap handling lives in HasapWidget. */
public class HasapWidgetSpend extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        HasapWidget.updateAll(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        HasapWidget.updateAll(context);
    }
}
