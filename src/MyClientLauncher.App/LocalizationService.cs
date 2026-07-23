using System.Globalization;
using System.Windows;

namespace MyClientLauncher.App;

public sealed class LocalizationService
{
    public string CurrentCultureName { get; private set; } = "ru-RU";

    public void Apply(string cultureName)
    {
        var culture = CultureInfo.GetCultureInfo(cultureName is "en-US" ? "en-US" : "ru-RU");
        CurrentCultureName = culture.Name;
        CultureInfo.CurrentCulture = culture;
        CultureInfo.CurrentUICulture = culture;
        var dictionaries = Application.Current.Resources.MergedDictionaries;
        var existing = dictionaries.FirstOrDefault(dictionary => dictionary.Source?.OriginalString.Contains("Strings.", StringComparison.Ordinal) == true);
        if (existing is not null) dictionaries.Remove(existing);
        dictionaries.Add(new ResourceDictionary { Source = new Uri($"Resources/Strings.{culture.Name}.xaml", UriKind.Relative) });
    }
}
