package io.github.shegare.reviewplus;

import com.intellij.collaboration.ui.codereview.comment.CodeReviewSubmittableTextViewModelBase;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Dispatchers;
import org.jetbrains.plugins.github.api.data.GHActor;
import org.jetbrains.plugins.github.pullrequest.comment.ui.GHPRNewThreadCommentViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.comment.GHPRCompactReviewThreadViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.comment.GHViewModelMentionCompletion;
import org.jetbrains.plugins.github.pullrequest.ui.comment.GHPRThreadsViewModels.ThreadMappingData;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.function.Supplier;

final class DraftFileReplyModel extends CodeReviewSubmittableTextViewModelBase
        implements GHPRNewThreadCommentViewModel {
    private final GHPRCompactReviewThreadViewModel thread;
    private final GHPRNewThreadCommentViewModel original;
    private final DraftFileReview review;
    private final Supplier<ThreadMappingData> metadata;

    private DraftFileReplyModel(CoroutineScope scope, GHPRCompactReviewThreadViewModel thread,
                                 DraftFileReview review, Supplier<ThreadMappingData> metadata) {
        super(thread.getNewReplyVm().getProject(), scope, "");
        this.thread = thread;
        this.original = thread.getNewReplyVm();
        this.review = review;
        this.metadata = metadata;
    }

    static GHPRCompactReviewThreadViewModel wrap(CoroutineScope scope, GHPRCompactReviewThreadViewModel thread,
                                                 DraftFileReview review, Supplier<Map<String, ThreadMappingData>> metadata) {
        var editor = new DraftFileReplyModel(scope, thread, review, () -> metadata.get().get(thread.getId()));
        return (GHPRCompactReviewThreadViewModel) Proxy.newProxyInstance(
                GHPRCompactReviewThreadViewModel.class.getClassLoader(),
                new Class<?>[] {GHPRCompactReviewThreadViewModel.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getNewReplyVm")) {
                        return editor;
                    }
                    if (method.getName().equals("startWritingReply")) {
                        thread.startWritingReply();
                        editor.requestFocus();
                        return null;
                    }
                    try {
                        return method.invoke(thread, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
    }

    @Override
    public GHActor getCurrentUser() {
        return original.getCurrentUser();
    }

    @Override
    public void withMentionCompletionModel(Function1<? super GHViewModelMentionCompletion, Unit> consumer) {
        original.withMentionCompletionModel(consumer);
    }

    @Override
    public void submit() {
        var mapping = metadata.get();
        if (mapping == null || !mapping.getThreadData().getViewerCanReply()
                || mapping.getThreadData().getComments().isEmpty()) {
            return;
        }
        String rootComment = mapping.getThreadData().getComments().getFirst().getId();
        // Rider's default reply submits a new review immediately when there is no draft yet.
        submit((body, continuation) -> BuildersKt.withContext(Dispatchers.getIO(), (scope, next) -> {
            try {
                review.addReply(rootComment, body);
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
            SwingUtilities.invokeLater(() -> {
                getText().setValue("");
                thread.stopWritingReply();
            });
            return Unit.INSTANCE;
        }, continuation));
    }
}
