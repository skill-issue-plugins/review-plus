package io.github.shegare.reviewplus;

import com.intellij.openapi.progress.CoroutinesKt;
import com.intellij.openapi.progress.ProgressIndicator;
import org.jetbrains.plugins.github.api.GHGQLRequests;
import org.jetbrains.plugins.github.api.GithubApiRequestExecutor;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequestReviewComment;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequestReviewCommentState;
import org.jetbrains.plugins.github.api.data.pullrequest.GHPullRequestReviewState;
import org.jetbrains.plugins.github.authentication.accounts.GithubAccount;
import org.jetbrains.plugins.github.pullrequest.data.GHPullRequestPendingReview;
import org.jetbrains.plugins.github.pullrequest.data.provider.GHPRReviewDataProvider;

import java.io.IOException;
import java.io.UncheckedIOException;

record DraftFileReview(GithubAccount account, GHPRReviewDataProvider provider) {
    void addComment(ProgressIndicator indicator, String path, String body) throws IOException {
        save((executor, reviewId) -> {
            var request = new AddFileReviewThreadRequest(account.getServer(), reviewId, path, body);
            var result = executor.execute(indicator, request);
            return result != null && "PENDING".equals(result.path("comments").path("nodes").path(0)
                    .path("state").asString(""));
        });
    }

    void addReply(String parentCommentId, String body) throws IOException {
        save((executor, reviewId) -> {
            var request = GHGQLRequests.PullRequest.Review.INSTANCE.addComment(account.getServer(), reviewId,
                    parentCommentId, body);
            GHPullRequestReviewComment result = CoroutinesKt.runBlockingCancellable((scope, continuation) -> {
                try {
                    return executor.execute(request, continuation);
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
            return result != null && result.getState() == GHPullRequestReviewCommentState.PENDING;
        });
    }

    private void save(ReviewOperation operation) throws IOException {
        try {
            CoroutinesKt.runBlockingCancellable((scope, continuation) -> provider.signalPendingReviewNeedsReload(continuation));
            GHPullRequestPendingReview pending = CoroutinesKt.runBlockingCancellable(
                    (scope, continuation) -> provider.loadPendingReview(continuation));
            if (pending == null) {
                pending = CoroutinesKt.runBlockingCancellable(
                        (scope, continuation) -> provider.createReview(null, null, continuation));
            }
            if (pending == null || pending.getState() != GHPullRequestReviewState.PENDING) {
                throw new IOException("No pending GitHub review is available.");
            }

            var executor = GithubApiRequestExecutor.Factory.getInstance().create(account);
            if (!operation.save(executor, pending.getId())) {
                throw new IOException("GitHub did not confirm a draft comment. Check your review before retrying.");
            }
        } finally {
            CoroutinesKt.runBlockingCancellable((scope, continuation) -> provider.signalPendingReviewNeedsReload(continuation));
            CoroutinesKt.runBlockingCancellable((scope, continuation) -> provider.signalThreadsNeedReload(continuation));
        }
    }

    @FunctionalInterface
    private interface ReviewOperation {
        boolean save(GithubApiRequestExecutor executor, String reviewId) throws IOException;
    }
}
