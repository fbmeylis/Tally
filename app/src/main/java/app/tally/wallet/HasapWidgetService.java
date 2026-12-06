package app.tally.wallet;

import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

/** Feeds the scrolling list inside the widget. */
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

        private static String initials(String name) {
            String[] w = name.trim().split("\\s+");
            StringBuilder b = new StringBuilder();
            if (w.length > 0 && !w[0].isEmpty()) {
                b.appendCodePoint(w[0].codePointAt(0));
            }
            if (w.length > 1 && !w[w.length - 1].isEmpty()) {
                b.appendCodePoint(w[w.length - 1].codePointAt(0));
            }
            return b.length() == 0 ? "?" : b.toString().toUpperCase();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_row);
            HasapWidget.Data data = d;
            if (position < 0 || position >= data.rows.size()) {
                return v;
            }
            HasapWidget.Row r = data.rows.get(position);
            v.setTextViewText(R.id.w_av, initials(r.name));
            v.setTextViewText(R.id.w_name, r.name);
            String amount = "acc".equals(data.tab)
                    ? (r.balance < 0 ? "−" : "") + HasapWidget.money(r.balance, data.cur, data.loc)
                    : HasapWidget.signed(r.balance, data.cur, data.loc);
            v.setTextViewText(R.id.w_amt, data.hide ? HasapWidget.MASK : amount);
            v.setTextColor(R.id.w_amt, c.getColor(
                    r.balance > 0 ? R.color.w_in : r.balance < 0 ? R.color.w_out : R.color.w_fg));
            v.setOnClickFillInIntent(R.id.w_row, new Intent().putExtra("person", r.id));
            return v;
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
