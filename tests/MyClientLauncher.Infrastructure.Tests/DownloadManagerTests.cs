using System.Net;
using System.Net.Http.Headers;
using System.Text;
using Microsoft.Extensions.Logging.Abstractions;
using MyClientLauncher.Core;
using MyClientLauncher.Infrastructure;

namespace MyClientLauncher.Infrastructure.Tests;

public sealed class DownloadManagerTests
{
    [Fact]
    public async Task SuccessfulDownloadIsStreamedAndVerified()
    {
        var payload = Encoding.UTF8.GetBytes("payload");
        using var directory = new TemporaryDirectory();
        using var manager = CreateManager(_ => Response(HttpStatusCode.OK, payload));
        var destination = System.IO.Path.Combine(directory.Path, "file.bin");

        var result = await manager.DownloadAsync(Request(payload, destination), null, TestContext.Current.CancellationToken);

        Assert.Equal(payload.Length, result.BytesWritten);
        Assert.Equal(payload, await File.ReadAllBytesAsync(destination, TestContext.Current.CancellationToken));
        Assert.False(File.Exists(destination + ".part"));
    }

    [Theory]
    [InlineData(HttpStatusCode.NotFound)]
    [InlineData(HttpStatusCode.Forbidden)]
    public async Task PermanentHttpFailureIsNotRetried(HttpStatusCode statusCode)
    {
        using var directory = new TemporaryDirectory();
        var calls = 0;
        using var manager = CreateManager(_ => { calls++; return Response(statusCode, []); });
        var exception = await Assert.ThrowsAsync<LauncherException>(() => manager.DownloadAsync(
            new DownloadRequest(new Uri("https://example.test/missing"), System.IO.Path.Combine(directory.Path, "file")), null,
            TestContext.Current.CancellationToken));
        Assert.Equal("HTTP-NOT-AVAILABLE", exception.ErrorCode);
        Assert.Equal(1, calls);
    }

    [Theory]
    [InlineData(HttpStatusCode.TooManyRequests)]
    [InlineData(HttpStatusCode.InternalServerError)]
    public async Task TransientHttpFailureIsRetried(HttpStatusCode statusCode)
    {
        var payload = Encoding.UTF8.GetBytes("ok");
        using var directory = new TemporaryDirectory();
        var calls = 0;
        using var manager = CreateManager(_ => ++calls == 1 ? Response(statusCode, []) : Response(HttpStatusCode.OK, payload), attempts: 2);
        var result = await manager.DownloadAsync(Request(payload, System.IO.Path.Combine(directory.Path, "file")), null,
            TestContext.Current.CancellationToken);
        Assert.Equal(2, calls);
        Assert.Equal(2, result.Attempts);
    }

    [Fact]
    public async Task RangeRequestResumesPartFile()
    {
        var all = Encoding.UTF8.GetBytes("abcd");
        using var directory = new TemporaryDirectory();
        var destination = System.IO.Path.Combine(directory.Path, "file");
        await File.WriteAllBytesAsync(destination + ".part", Encoding.UTF8.GetBytes("ab"), TestContext.Current.CancellationToken);
        using var manager = CreateManager(request =>
        {
            Assert.Equal(2, request.Headers.Range?.Ranges.Single().From);
            return Response(HttpStatusCode.PartialContent, Encoding.UTF8.GetBytes("cd"));
        });

        var result = await manager.DownloadAsync(Request(all, destination), null, TestContext.Current.CancellationToken);
        Assert.True(result.Resumed);
        Assert.Equal(all, await File.ReadAllBytesAsync(destination, TestContext.Current.CancellationToken));
    }

    [Fact]
    public async Task ServerWithoutRangeSupportRestartsFullDownload()
    {
        var all = Encoding.UTF8.GetBytes("abcd");
        using var directory = new TemporaryDirectory();
        var destination = System.IO.Path.Combine(directory.Path, "file");
        await File.WriteAllBytesAsync(destination + ".part", Encoding.UTF8.GetBytes("ab"), TestContext.Current.CancellationToken);
        using var manager = CreateManager(_ => Response(HttpStatusCode.OK, all));

        var result = await manager.DownloadAsync(Request(all, destination), null, TestContext.Current.CancellationToken);
        Assert.False(result.Resumed);
        Assert.Equal(all, await File.ReadAllBytesAsync(destination, TestContext.Current.CancellationToken));
    }

    [Fact]
    public async Task WrongContentLengthFailsBeforeCommit()
    {
        using var directory = new TemporaryDirectory();
        var destination = System.IO.Path.Combine(directory.Path, "file");
        using var manager = CreateManager(_ => Response(HttpStatusCode.OK, Encoding.UTF8.GetBytes("short")), attempts: 1);
        var exception = await Assert.ThrowsAsync<LauncherException>(() => manager.DownloadAsync(
            new DownloadRequest(new Uri("https://example.test/file"), destination, 20, null), null,
            TestContext.Current.CancellationToken));
        Assert.Equal("DOWNLOAD-FAILED", exception.ErrorCode);
        Assert.False(File.Exists(destination));
    }

    [Fact]
    public async Task TimeoutFailsWithoutCommittingPartAsReady()
    {
        using var directory = new TemporaryDirectory();
        var destination = System.IO.Path.Combine(directory.Path, "file");
        using var handler = new CallbackHandler(async (_, token) =>
        {
            await Task.Delay(TimeSpan.FromSeconds(5), token);
            return Response(HttpStatusCode.OK, []);
        });
        using var client = new HttpClient(handler) { Timeout = TimeSpan.FromMilliseconds(25) };
        using var manager = new DownloadManager(client, new Sha256HashService(), NullLogger<DownloadManager>.Instance, maximumAttempts: 1);
        await Assert.ThrowsAsync<LauncherException>(() => manager.DownloadAsync(
            new DownloadRequest(new Uri("https://example.test/slow"), destination), null, TestContext.Current.CancellationToken));
        Assert.False(File.Exists(destination));
    }

    [Fact]
    public async Task UserCancellationIsPropagated()
    {
        using var directory = new TemporaryDirectory();
        using var handler = new CallbackHandler(async (_, token) =>
        {
            await Task.Delay(TimeSpan.FromSeconds(5), token);
            return Response(HttpStatusCode.OK, []);
        });
        using var client = new HttpClient(handler);
        using var manager = new DownloadManager(client, new Sha256HashService(), NullLogger<DownloadManager>.Instance, maximumAttempts: 1);
        using var cancellation = new CancellationTokenSource(TimeSpan.FromMilliseconds(25));
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => manager.DownloadAsync(
            new DownloadRequest(new Uri("https://example.test/slow"), System.IO.Path.Combine(directory.Path, "file")), null, cancellation.Token));
    }

    private static DownloadRequest Request(byte[] payload, string destination)
    {
        var hash = new Sha256HashService().ComputeSha256(payload);
        return new DownloadRequest(new Uri("https://example.test/file"), destination, payload.Length, hash);
    }

    private static DownloadManager CreateManager(Func<HttpRequestMessage, HttpResponseMessage> callback, int attempts = 1)
    {
        var handler = new CallbackHandler((request, _) => Task.FromResult(callback(request)));
        return new DownloadManager(new HttpClient(handler), new Sha256HashService(), NullLogger<DownloadManager>.Instance,
            maximumAttempts: attempts, ownsClient: true);
    }

    private static HttpResponseMessage Response(HttpStatusCode status, byte[] payload)
    {
        var response = new HttpResponseMessage(status) { Content = new ByteArrayContent(payload) };
        if (status == HttpStatusCode.TooManyRequests) response.Headers.RetryAfter = new RetryConditionHeaderValue(TimeSpan.Zero);
        return response;
    }

    private sealed class CallbackHandler(Func<HttpRequestMessage, CancellationToken, Task<HttpResponseMessage>> callback) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
            => callback(request, cancellationToken);
    }
}
