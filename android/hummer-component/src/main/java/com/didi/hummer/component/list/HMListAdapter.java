package com.didi.hummer.component.list;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.didi.hummer.core.engine.JSCallback;
import com.didi.hummer.core.engine.JSValue;
import com.didi.hummer.pool.ObjectPool;
import com.didi.hummer.render.component.view.HMBase;
import com.didi.hummer.render.component.view.HummerLayoutExtendView;
import com.didi.hummer.render.style.HummerNode;

import java.util.IdentityHashMap;
import java.util.Map;

public class HMListAdapter extends RecyclerView.Adapter<HMListAdapter.ViewHolder> {

    private RecyclerView recyclerView;
    private int itemCount;
    private JSCallback typeCallback;
    private JSCallback createCallback;
    private JSCallback updateCallback;

    private Context mContext;

    private ObjectPool instanceManager;

    /** adapter 自己 protect 过的条目，解保护时按 holder 找回原始的 JSValue 包装。 */
    private final Map<RecyclerView.ViewHolder, JSValue> holderItems = new IdentityHashMap<>();
    private final HMListItemProtection itemProtection = new HMListItemProtection();

    public HMListAdapter(Context context, ObjectPool instanceManager) {
        this.mContext = context;
        this.instanceManager = instanceManager;
    }

    /**
     * List.onDestroy 会走到这里（JS 对象被回收时由 Recycler 触发；页面退出时由 ComponentPool 遍历触发），
     * 释放 adapter 留下的所有条目保护，否则条目 JS 对象永远不会 GC。
     */
    public void destroy() {
        // 先用 T58 r10 的显式栈把每个条目子树一次性解保护，再释放条目根 JSValue。
        for (RecyclerView.ViewHolder holder : holderItems.keySet()) {
            releaseItemSubtree(holder);
        }
        itemProtection.releaseAll();
        holderItems.clear();
        if (typeCallback != null) {
            typeCallback.release();
        }
        if (createCallback != null) {
            createCallback.release();
        }
        if (updateCallback != null) {
            updateCallback.release();
        }
    }

    /**
     * 给 RecyclerView 用的回收池：超上限时 RecyclerView 直接丢弃 ViewHolder 且不回调，
     * 这里对比放入前后池内数量，丢掉的那一个立即解保护；仍在池里等复用的保持保护。
     */
    public RecyclerView.RecycledViewPool createRecycledViewPool() {
        return new RecyclerView.RecycledViewPool() {
            @Override
            public void putRecycledView(RecyclerView.ViewHolder scrap) {
                int viewType = scrap.getItemViewType();
                int before = getRecycledViewCount(viewType);
                super.putRecycledView(scrap);
                if (getRecycledViewCount(viewType) == before) {
                    releaseHolderItem(scrap);
                }
            }
        };
    }

    private void releaseHolderItem(RecyclerView.ViewHolder holder) {
        JSValue value = holderItems.remove(holder);
        if (value != null) {
            releaseItemSubtree(holder);
            itemProtection.release(value);
        }
    }

    /** 沿用 T58 r10 的显式栈，一个条目里的 View/Text 子树不用等逐层 onDestroy 的 post。 */
    private void releaseItemSubtree(RecyclerView.ViewHolder holder) {
        if (holder instanceof ViewHolder) {
            HummerLayoutExtendView.releaseSubtree(((ViewHolder) holder).hmBase);
        }
    }

    @Override
    public void onAttachedToRecyclerView(RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        this.recyclerView = recyclerView;
    }

    @Override
    public void onDetachedFromRecyclerView(RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        this.recyclerView = null;
    }

    @Override
    public int getItemViewType(int position) {
        if (typeCallback == null) {
            return super.getItemViewType(position);
        }

        Object retType = typeCallback.call(position);
        if (retType == null) {
            return super.getItemViewType(position);
        }

        return ((Number) retType).intValue();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (createCallback == null) {
            return new ViewHolder(null);
        }

        Object createdViewObj = createCallback.call(viewType);
        if (!(createdViewObj instanceof JSValue)) {
            return new ViewHolder(null);
        }

        JSValue createdView = (JSValue) createdViewObj;
        HMBase view = instanceManager.get(createdView.getLong("objID"));
        if (view == null) {
            // 没找到原生控件：JSCallback.call 返回时自带的强引用不要留。
            createdView.unprotect();
            return new ViewHolder(null);
        }

        // JSCallback.call 的返回值在 NAPI 侧自带一个强引用（isStrongRef=true），
        // 直接当作 adapter 在 ViewHolder 生命周期内的持有；销毁或回收池丢弃时 unprotect 一次。
        itemProtection.track(createdView);
        ViewHolder holder = new ViewHolder(view);
        holderItems.put(holder, createdView);
        return holder;
    }


    @Override
    public void onBindViewHolder(@NonNull ViewHolder viewHolder, int position) {
        if (updateCallback == null || viewHolder.getJSValue() == null) {
            return;
        }

        updateCallback.call(position, viewHolder.getJSValue());
    }

    @Override
    public int getItemCount() {
        return itemCount;
    }

    public void setTypeCallback(JSCallback callback) {
        this.typeCallback = callback;
    }

    public void setCreateCallback(JSCallback callback) {
        this.createCallback = callback;
    }

    public void setUpdateCallback(JSCallback callback) {
        this.updateCallback = callback;
    }

    public void refresh(int count) {
        refresh(count, false);
    }

    public void refresh(int count, boolean isLoadMore) {
        int lastCount = itemCount;
        this.itemCount = count;
        if (isLoadMore && count > lastCount) {
            notifyItemRangeInserted(lastCount, count - lastCount);
        } else {
            notifyDataSetChanged();
        }
    }

    private void setLayoutParams(View view) {
        RecyclerView.LayoutManager layoutManager = recyclerView.getLayoutManager();
        view.setLayoutParams(ListUtil.isVertical(layoutManager) ?
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) :
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        private HMBase hmBase;

        public ViewHolder(HMBase hmBase) {
            super(hmBase == null ? new View(mContext) : hmBase.getView());
            setLayoutParams(itemView);
            this.hmBase = hmBase;
        }

        public JSValue getJSValue() {
            return hmBase == null ? null : hmBase.getJSValue();
        }

        public HummerNode getNode() {
            return hmBase == null ? null : hmBase.getNode();
        }
    }
}
