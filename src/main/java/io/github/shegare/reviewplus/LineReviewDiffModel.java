package io.github.shegare.reviewplus;

import com.intellij.collaboration.async.CoroutineUtilKt;
import com.intellij.collaboration.util.RefComparisonChange;
import com.intellij.diff.util.Side;
import kotlin.Pair;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.FlowKt;
import kotlinx.coroutines.flow.StateFlow;
import org.jetbrains.plugins.github.pullrequest.ui.comment.GHPRThreadsViewModels.ThreadMappingData;
import org.jetbrains.plugins.github.pullrequest.ui.diff.GHPRDiffReviewViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.diff.GHPRDiffViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.diff.GHPRReviewThreadDiffViewModel;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class LineReviewDiffModel {
    private LineReviewDiffModel() {
    }

    static GHPRDiffViewModel wrap(GHPRDiffViewModel model, CoroutineScope scope, RefComparisonChange change,
                                 StateFlow<Map<String, ThreadMappingData>> metadata) {
        return (GHPRDiffViewModel) Proxy.newProxyInstance(GHPRDiffViewModel.class.getClassLoader(),
                new Class<?>[] {GHPRDiffViewModel.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getViewModelFor") && change.equals(args[0])) {
                        return FlowKt.map(model.getViewModelFor(change), (file, continuation) ->
                                file == null ? null : wrapFile(file, scope, metadata));
                    }
                    return invoke(model, method, args);
                });
    }

    static GHPRDiffReviewViewModel wrapFile(GHPRDiffReviewViewModel file, CoroutineScope scope,
                                           StateFlow<Map<String, ThreadMappingData>> metadata) {
        StateFlow<List<GHPRReviewThreadDiffViewModel>> threads = CoroutineUtilKt.combineState(scope,
                file.getThreads(), metadata, LineReviewDiffModel::lineThreads);
        Flow<Set<Pair<Side, Integer>>> updates = FlowKt.flatMapLatest(threads, (items, continuation) -> {
            if (items.isEmpty()) {
                return FlowKt.flowOf(Set.of());
            }
            // A mapping can change during rediff without the list of thread models changing.
            var mappings = FlowKt.merge(items.stream().map(GHPRReviewThreadDiffViewModel::getMapping).toList());
            return FlowKt.map(mappings, (mapping, next) -> locations(items));
        });
        var gutter = CoroutineUtilKt.stateInNow(updates, scope, locations(threads.getValue()));
        return (GHPRDiffReviewViewModel) Proxy.newProxyInstance(GHPRDiffReviewViewModel.class.getClassLoader(),
                new Class<?>[] {GHPRDiffReviewViewModel.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getThreads" -> threads;
                    case "getLocationsWithDiscussions" -> gutter;
                    default -> invoke(file, method, args);
                });
    }

    static List<GHPRReviewThreadDiffViewModel> lineThreads(Collection<GHPRReviewThreadDiffViewModel> items,
                                                         Map<String, ThreadMappingData> metadata) {
        return items.stream().filter(item -> !FileReviewDiffExtension.isFileThread(metadata.get(item.getId()))).toList();
    }

    private static Set<Pair<Side, Integer>> locations(List<GHPRReviewThreadDiffViewModel> items) {
        Set<Pair<Side, Integer>> locations = new HashSet<>();
        for (var item : items) {
            var mapping = item.getMapping().getValue();
            if (mapping != null && mapping.isVisible() && mapping.getLocation() != null) {
                var location = mapping.getLocation();
                locations.add(new Pair<>(location.getSide(), location.getLineIdx()));
            }
        }
        return locations;
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException exception) {
            throw exception.getCause();
        }
    }
}
