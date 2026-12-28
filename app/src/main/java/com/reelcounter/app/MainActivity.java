package com.reelcounter.app;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

/**
 * A minimal tally counter. Increment, decrement, and reset a running count
 * that survives configuration changes (e.g. screen rotation).
 */
public class MainActivity extends Activity {

    private static final String STATE_COUNT = "count";

    private int count = 0;
    private TextView countView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        if (savedInstanceState != null) {
            count = savedInstanceState.getInt(STATE_COUNT, 0);
        }

        countView = findViewById(R.id.count);
        Button increment = findViewById(R.id.increment);
        Button decrement = findViewById(R.id.decrement);
        Button reset = findViewById(R.id.reset);

        increment.setOnClickListener(v -> {
            count++;
            render();
        });
        decrement.setOnClickListener(v -> {
            if (count > 0) {
                count--;
            }
            render();
        });
        reset.setOnClickListener(v -> {
            count = 0;
            render();
        });

        render();
    }

    private void render() {
        countView.setText(String.valueOf(count));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_COUNT, count);
    }
}
