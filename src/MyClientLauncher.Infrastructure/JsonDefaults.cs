using System.Text.Json;
using System.Text.Json.Serialization;

namespace MyClientLauncher.Infrastructure;

public static class JsonDefaults
{
    public static JsonSerializerOptions Strict { get; } = new()
    {
        PropertyNameCaseInsensitive = false,
        ReadCommentHandling = JsonCommentHandling.Disallow,
        AllowTrailingCommas = false,
        UnmappedMemberHandling = JsonUnmappedMemberHandling.Disallow,
        MaxDepth = 32,
        WriteIndented = true,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };
}
