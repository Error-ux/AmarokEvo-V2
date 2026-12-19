package deltazero.amarok.ui;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import deltazero.amarok.PrefMgr;
import deltazero.amarok.utils.AppExecutors;
import deltazero.amarok.utils.AppInfoUtil;
import deltazero.amarok.utils.AppInfoUtil.AppInfo;
import deltazero.amarok.utils.SecurityUtil;

public class AppListViewModel extends AndroidViewModel {

    public enum FilterMode {
        ALL,
        USER,
        SYSTEM
    }

    private final AppInfoUtil appInfoUtil;
    private final MutableLiveData<List<AppInfo>> appList = new MutableLiveData<>();
    private final MutableLiveData<String> searchQuery = new MutableLiveData<>("");
    private final MutableLiveData<Boolean> showSystemApps = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> showRootApps = new MutableLiveData<>(false);
    private final MutableLiveData<FilterMode> filterMode = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> isLoading = new MutableLiveData<>(false);

    public AppListViewModel(@NonNull Application application) {
        super(application);
        appInfoUtil = new AppInfoUtil(application);
        refreshApps();
    }

    public LiveData<List<AppInfo>> getAppList() {
        return appList;
    }

    public LiveData<Boolean> isLoading() {
        return isLoading;
    }

    public LiveData<Boolean> getShowSystemApps() {
        return showSystemApps;
    }

    public LiveData<Boolean> getShowRootApps() {
        return showRootApps;
    }

    public LiveData<FilterMode> getFilterMode() {
        return filterMode;
    }

    public void setSearchQuery(String query) {
        searchQuery.setValue(query);
        updateAppList();
    }

    public void setFilterMode(FilterMode mode) {
        filterMode.setValue(mode);
        updateAppList();
    }

    public void toggleSystemApps() {
        Boolean current = showSystemApps.getValue();
        showSystemApps.setValue(current == null || !current);
        updateAppList();
    }

    public void toggleRootApps() {
        Boolean current = showRootApps.getValue();
        showRootApps.setValue(current == null || !current);
        updateAppList();
    }

    public void refreshApps() {
        isLoading.postValue(true);
        AppExecutors.io().execute(() -> {
            appInfoUtil.refresh();
            updateAppListSync();
            isLoading.postValue(false);
        });
    }

    public void toggleAppHidden(AppInfo app) {
        if (SecurityUtil.isDecoyMode()) return;
        Set<String> hiddenApps = PrefMgr.getHideApps();
        if (hiddenApps.contains(app.packageName())) {
            hiddenApps.remove(app.packageName());
        } else {
            hiddenApps.add(app.packageName());
        }
        PrefMgr.setHideApps(hiddenApps);
    }

    private void updateAppList() {
        AppExecutors.io().execute(this::updateAppListSync);
    }

    private void updateAppListSync() {
        String query = searchQuery.getValue();
        String cleanQuery = (query == null || query.isEmpty()) ? null : query;
        FilterMode mode = filterMode.getValue();
        boolean showRoot = Boolean.TRUE.equals(showRootApps.getValue());

        if (mode == null) {
            boolean showSystem = Boolean.TRUE.equals(showSystemApps.getValue());
            appList.postValue(appInfoUtil.getFilteredApps(cleanQuery, showSystem, showRoot));
            return;
        }

        List<AppInfo> all = appInfoUtil.getFilteredApps(cleanQuery, true, showRoot);
        if (mode == FilterMode.ALL) {
            appList.postValue(all);
            return;
        }

        List<AppInfo> result = new ArrayList<>();
        for (AppInfo app : all) {
            if (mode == FilterMode.USER && !app.isSystemApp()) {
                result.add(app);
            } else if (mode == FilterMode.SYSTEM && app.isSystemApp()) {
                result.add(app);
            }
        }
        appList.postValue(result);
    }
}
