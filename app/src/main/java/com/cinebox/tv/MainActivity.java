package com.cinebox.tv;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.parseColor("#111318"));
        layout.setPadding(32, 32, 32, 32);

        TextView titleView = new TextView(this);
        titleView.setText("CINE BOX TV");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(26f);
        layout.addView(titleView);

        TextView infoView = new TextView(this);
        infoView.setText("Remote (D-Pad) ဖြင့် ရွေးချယ်ပြီး OK နှိပ်ပါ");
        infoView.setTextColor(Color.LTGRAY);
        infoView.setTextSize(15f);
        infoView.setPadding(0, 8, 0, 24);
        layout.addView(infoView);

        ListView listView = new ListView(this);
        ArrayList<String> items = new ArrayList<>();
        items.add("Cine Box Web Catalog ဖွင့်ရန်");
        items.add("VLC Player ဖွင့်ရန်");

        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_list_item_1,
                items
        );
        listView.setAdapter(adapter);
        layout.addView(listView);

        setContentView(layout);

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position == 0) {
                    Intent browserIntent = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://raspy-hat-f64f.bugwer34.workers.dev/"));
                    startActivity(browserIntent);
                } else if (position == 1) {
                    Intent vlcIntent = getPackageManager().getLaunchIntentForPackage("org.videolan.vlc");
                    if (vlcIntent != null) {
                        startActivity(vlcIntent);
                    } else {
                        Intent fallback = new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://raspy-hat-f64f.bugwer34.workers.dev/"));
                        startActivity(fallback);
                    }
                }
            }
        });
    }
}
