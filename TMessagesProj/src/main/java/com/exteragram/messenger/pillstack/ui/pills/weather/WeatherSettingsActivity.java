package com.exteragram.messenger.pillstack.ui.pills.weather;

import android.Manifest;
import android.content.Context;
import android.location.LocationManager;
import android.view.View;
import java.util.ArrayList;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Components.*;
import org.telegram.ui.LocationActivity;
import org.telegram.ui.Stories.recorder.Weather;
import static org.telegram.messenger.LocaleController.getString;
import static com.exteragram.messenger.pillstack.core.PillStackConfig.*;

public class WeatherSettingsActivity extends UniversalFragment {
    public static boolean granted() {
        Context c = ApplicationLoader.applicationContext;
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==0 || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==0;
    }
    public static boolean enabled() {
        LocationManager m=(LocationManager)ApplicationLoader.applicationContext.getSystemService(Context.LOCATION_SERVICE);
        return m!=null && (m.isProviderEnabled(LocationManager.GPS_PROVIDER) || m.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
    }
    public static void fetch(Utilities.Callback<Weather.State> cb) {
        if (getUseCurrentLocation()) Weather.fetch(false,cb);
        else Weather.fetch(Double.parseDouble(getPreferences().getString("lat","0")), Double.parseDouble(getPreferences().getString("lon","0")),cb);
    }
    protected String getTitle(){return getString(R.string.WeatherPill);}
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.WeatherLocation)));
        items.add(UItem.asRadio(1,getString(R.string.CurrentLocation)).setChecked(getUseCurrentLocation()));
        items.add(UItem.asRadio(2,getString(R.string.SelectLocation)).setChecked(!getUseCurrentLocation()));
        if(!getUseCurrentLocation()) items.add(UItem.asButton(2,R.drawable.filled_location,getPreferences().getString("place","")));
        else if(!granted()) items.add(UItem.asButton(1,getString(R.string.WeatherLocationPermissionGrant)).accent());
        else if(!enabled()) items.add(UItem.asButton(3,getString(R.string.WeatherLocationServicesEnable)).accent());
        items.add(UItem.asShadow(getString(R.string.WeatherSettingsInfo)));
    }
    public void onResume(){super.onResume(); if(listView!=null)listView.adapter.update(false);}
    protected boolean onLongClick(UItem i, View v,int p,float x,float y){return false;}
    protected void onClick(UItem i,View v,int p,float x,float y) {
        if(i.id==3) getParentActivity().startActivity(new android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        if(i.id==1) {
            getEditor().putBoolean("location",true).apply();
            if (!granted()) Weather.getUserLocation(true, location -> {refresh(1); if(listView!=null)listView.adapter.update(false);});
            else refresh(1);
            listView.adapter.update(true);
        }
        if(i.id==2) {
            LocationActivity picker=new LocationActivity(ChatAttachAlertLocationLayout.LOCATION_TYPE_BIZ);
            picker.setDelegate((media,live,notify,date,stars)->{
                if(media.geo==null)return;
                String lat=String.valueOf(media.geo.lat),lon=String.valueOf(media.geo._long);
                getEditor().putBoolean("location",false).putString("lat",lat).putString("lon",lon)
                    .putString("place",android.text.TextUtils.isEmpty(media.address)?lat+", "+lon:media.address).apply();
                refresh(1);
            });
            presentFragment(picker);
        }
    }
}
