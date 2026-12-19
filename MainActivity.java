package com.allaboutandroid.wifireminder;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(WifiHelper.class);
        super.onCreate(savedInstanceState);
    }
}
