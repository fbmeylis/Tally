package app.tally.wallet;

import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

/** Feeds the scrolling list inside the widget on phones older than Android 12. */
public class HasapWidgetService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext());
    }

    private static final class Factory implements RemoteViewsFactory {
        private final Context c;
        private HasapWidget.Data d = new HasapWidget.Data();

        Factory(Context c) {
            this.c = c;
        }

        @Override
        public void onCreate() {
        }

        @Override
        public void onDataSetChanged() {
            d = HasapWidget.compute(c);
        }

        @Override
        public void onDestroy() {
        }

        @Override
        public int getCount() {
            return d.rows.size();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            HasapWidget.Data data = d;
            if (position < 0 || position >= data.rows.size()) {
                return new RemoteViews(c.getPackageName(), R.layout.widget_row);
            }
            return HasapWidget.row(c, data, data.rows.get(position));
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return false;
        }
    }
}
