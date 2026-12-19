package io.github.shegare.reviewplus;

import com.intellij.collaboration.ui.ComponentListPanelFactory;
import com.intellij.collaboration.ui.codereview.diff.DiscussionsViewOption;
import com.intellij.collaboration.util.RefComparisonChange;
import com.intellij.diff.DiffContext;
import com.intellij.diff.DiffExtension;
import com.intellij.diff.FrameDiffTool;
import com.intellij.diff.requests.DiffRequest;
import com.intellij.diff.tools.util.base.DiffPanelBase;
import com.intellij.diff.tools.util.base.DiffViewerBase;
import com.intellij.diff.tools.util.base.DiffViewerListener;
import com.intellij.openapi.application.ApplicationActivationListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.IdeFrame;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import icons.CollaborationToolsIcons;
import kotlin.Unit;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.CoroutineScopeKt;
import kotlinx.coroutines.CoroutineStart;
import kotlinx.coroutines.Dispatchers;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.FlowKt;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequestReviewThreadSubjectType;
import org.jetbrains.plugins.github.pullrequest.data.GHPRDataContext;
import org.jetbrains.plugins.github.pullrequest.data.provider.GHPRReviewDataProvider;
import org.jetbrains.plugins.github.pullrequest.ui.comment.GHPRCompactReviewThreadViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.comment.GHPRThreadsViewModels;
import org.jetbrains.plugins.github.pullrequest.ui.comment.GHPRThreadsViewModels.ThreadMappingData;
import org.jetbrains.plugins.github.pullrequest.ui.diff.GHPRDiffViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.diff.GHPRDiffViewModelImpl;
import org.jetbrains.plugins.github.pullrequest.ui.editor.GHPRReviewEditorComponentsFactory;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.lang.reflect.Field;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public final class FileReviewDiffExtension extends DiffExtension {
    private static final Logger LOG = Logger.getInstance(FileReviewDiffExtension.class);

    @Override
    public void onViewerCreated(FrameDiffTool.DiffViewer viewer, DiffContext context, DiffRequest request) {
        var key = GHPRDiffViewModel.Companion.getKEY();
        var vm = context.getUserData(key);
        var change = request.getUserData(RefComparisonChange.Companion.getKEY());
        if (!(vm instanceof GHPRDiffViewModelImpl model) || change == null
                || !(viewer instanceof DiffViewerBase diffViewer)
                || !(viewer.getComponent() instanceof DiffPanelBase diffPanel)) {
            return;
        }

        var threads = diffField(model, "threadsVm", GHPRThreadsViewModels.class);
        var dataContext = diffField(model, "dataContext", GHPRDataContext.class);
        var provider = diffField(model, "reviewDataProvider", GHPRReviewDataProvider.class);
        if (threads == null || dataContext == null || provider == null) {
            return;
        }
        var scope = CoroutineScopeKt.CoroutineScope(Dispatchers.getMain());
        if (!Disposer.tryRegister(viewer, () -> CoroutineScopeKt.cancel(scope, null))) {
            CoroutineScopeKt.cancel(scope, null);
            return;
        }
        var repository = dataContext.getRepositoryDataService().getRepositoryMapping().getGitRepository();
        String path = FileReviewPath.relativePath(change, repository.getRoot().getPath());
        var review = new DraftFileReview(dataContext.getSecurityService().getAccount(), provider);

        Flow<List<GHPRCompactReviewThreadViewModel>> fileThreads = FlowKt.combine(
                threads.getCompactThreads(), threads.getThreadMappingData(), vm.getDiscussionsViewOption(),
                (items, mappings, option, continuation) -> selectFileThreads(items, mappings, option, change, path));
        var panel = new ThreadsPanel(scope, fileThreads, review, threads);
        diffPanel.setTopPanel(panel);

        // The bundled extension reads this key while creating the viewer and retains its own reference.
        var lineOnly = LineReviewDiffModel.wrap(model, scope, change, threads.getThreadMappingData());
        context.putUserData(key, lineOnly);
        Runnable restore = () -> {
            if (context.getUserData(key) == lineOnly) {
                context.putUserData(key, model);
            }
        };
        diffViewer.addListener(new DiffViewerListener() {
            @Override
            protected void onInit() {
                restore.run();
            }
        });
        SwingUtilities.invokeLater(restore);
        refreshVisibleThreads(viewer, diffPanel, scope, provider);
    }

    private static void refreshVisibleThreads(FrameDiffTool.DiffViewer viewer, DiffPanelBase panel, CoroutineScope scope,
                                              GHPRReviewDataProvider provider) {
        Runnable refresh = () -> {
            if (panel.isShowing()) {
                BuildersKt.launch(scope, EmptyCoroutineContext.INSTANCE, CoroutineStart.DEFAULT,
                        (refreshScope, continuation) -> provider.signalThreadsNeedReload(continuation));
            }
        };
        HierarchyListener onShowing = event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                refresh.run();
            }
        };
        panel.addHierarchyListener(onShowing);
        Disposer.register(viewer, () -> panel.removeHierarchyListener(onShowing));
        ApplicationManager.getApplication().getMessageBus().connect(viewer).subscribe(ApplicationActivationListener.TOPIC,
                new ApplicationActivationListener() {
                    @Override
                    public void applicationActivated(IdeFrame ideFrame) {
                        refresh.run();
                    }
                });
        refresh.run();
    }

    private static <T> T diffField(GHPRDiffViewModelImpl model, String name, Class<T> type) {
        try {
            Field field = GHPRDiffViewModelImpl.class.getDeclaredField(name);
            return field.trySetAccessible() ? type.cast(field.get(model)) : null;
        } catch (ReflectiveOperationException exception) {
            LOG.warn("Could not access GitHub diff field " + name, exception);
            return null;
        }
    }

    static boolean isFileThread(ThreadMappingData mapping) {
        return mapping != null && mapping.getThreadData().getSubjectType() == GHPullRequestReviewThreadSubjectType.FILE;
    }

    static List<GHPRCompactReviewThreadViewModel> selectFileThreads(Collection<GHPRCompactReviewThreadViewModel> items,
            Map<String, ThreadMappingData> mappings, DiscussionsViewOption option, RefComparisonChange change,
            String path) {
        if (option == DiscussionsViewOption.DONT_SHOW) {
            return List.of();
        }
        return items.stream().filter(item -> {
            var mapping = mappings.get(item.getId());
            if (!isFileThread(mapping) || (option == DiscussionsViewOption.UNRESOLVED_ONLY
                    && mapping.getThreadData().isResolved())) {
                return false;
            }
            return change.equals(mapping.getChange()) || (path != null && path.equals(mapping.getThreadData().getPath()));
        }).toList();
    }

    private static final class ThreadsPanel extends JPanel {
        private final ActionLink header = new ActionLink();

        private ThreadsPanel(CoroutineScope scope, Flow<List<GHPRCompactReviewThreadViewModel>> threads,
                             DraftFileReview review, GHPRThreadsViewModels models) {
            super(new BorderLayout(0, JBUI.scale(4)));
            var contents = ComponentListPanelFactory.INSTANCE.createVertical(scope, threads, panel -> {
                panel.setOpaque(false);
                return Unit.INSTANCE;
            }, JBUI.scale(8), (cardScope, thread) -> GHPRReviewEditorComponentsFactory.INSTANCE.createThreadIn(cardScope,
                    DraftFileReplyModel.wrap(cardScope, thread, review, models.getThreadMappingData()::getValue)));
            var scroll = new JBScrollPane(contents) {
                @Override
                public Dimension getPreferredSize() {
                    return new Dimension(JBUI.scale(240), Math.min(super.getPreferredSize().height, JBUI.scale(320)));
                }
            };
            scroll.setBorder(JBUI.Borders.empty());
            scroll.setHorizontalScrollBarPolicy(JBScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            header.setHorizontalAlignment(ActionLink.LEFT);
            header.setIcon(CollaborationToolsIcons.Comment);
            header.addActionListener(event -> {
                scroll.setVisible(!scroll.isVisible());
                header.setToolTipText(scroll.isVisible() ? "Hide file comments" : "Show file comments");
                revalidate();
                repaint();
            });
            add(header, BorderLayout.NORTH);
            add(scroll, BorderLayout.CENTER);
            setBorder(JBUI.Borders.empty(4, 8));
            setVisible(false);

            FlowKt.launchIn(FlowKt.onEach(threads, (items, continuation) -> {
                int count = items.size();
                header.setText(Integer.toString(count));
                header.getAccessibleContext().setAccessibleName("File comments (" + count + ")");
                header.setToolTipText(scroll.isVisible() ? "Hide file comments" : "Show file comments");
                setVisible(count != 0);
                return Unit.INSTANCE;
            }), scope);
        }
    }
}
