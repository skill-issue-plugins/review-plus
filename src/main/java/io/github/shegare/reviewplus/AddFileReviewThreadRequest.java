package io.github.shegare.reviewplus;

import org.jetbrains.plugins.github.api.GithubApiContentHelper;
import org.jetbrains.plugins.github.api.GithubApiRequest;
import org.jetbrains.plugins.github.api.GithubApiResponse;
import org.jetbrains.plugins.github.api.GithubServerPath;
import org.jetbrains.plugins.github.api.data.graphql.GHGQLRateLimit;
import org.jetbrains.plugins.github.exceptions.GithubJsonException;
import kotlin.Pair;
import tools.jackson.databind.JsonNode;

import java.util.Map;

final class AddFileReviewThreadRequest extends GithubApiRequest.Post.GQLQuery<JsonNode> {
    private static final String OPERATION = "AddFileReviewThread";
    private static final String MUTATION = """
            mutation AddFileReviewThread($reviewId: ID!, $path: String!, $body: String!) {
              addPullRequestReviewThread(input: {
                pullRequestReviewId: $reviewId, path: $path, body: $body, subjectType: FILE
              }) {
                thread { id comments(first: 1) { nodes { state } } }
              }
            }
            """;

    private final String requestBody;

    AddFileReviewThreadRequest(GithubServerPath server, String reviewId, String path, String body)
            throws GithubJsonException {
        super(server.toGraphQLUrl(), OPERATION, Map.of());
        var variables = Map.of("reviewId", reviewId, "path", path, "body", body);
        requestBody = GithubApiContentHelper.toJson(Map.of("query", MUTATION, "variables", variables), true);
        withOperationName(OPERATION);
    }

    @Override
    public String getBody() {
        return requestBody;
    }

    @Override
    public Class<?> getClazz$intellij_vcs_github() {
        return JsonNode.class;
    }

    @Override
    public Pair<JsonNode, GHGQLRateLimit> extractResultWithCost(GithubApiResponse response) {
        return parseResponse(response, JsonNode.class, new String[] {"addPullRequestReviewThread", "thread"});
    }
}
