import com.sourcegraph.demo.bigbadmonolith.util.DateTimeUtils;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import java.util.TimeZone;

/** Executável pelo source launcher do JDK 21, contra as classes de cada snapshot. */
class DateCompatibilityProbe {
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
        DateTimeZone.setDefault(DateTimeZone.forID("America/Sao_Paulo"));
        DateTime input = new DateTime(2026, 11, 29, 0, 30, DateTimeZone.forOffsetHours(14));
        String nullException;
        try {
            DateTimeUtils.formatDateTimeVerbose(null);
            nullException = "none";
        } catch (Exception exception) {
            nullException = exception.getClass().getName();
        }
        System.out.printf("{\"display_other_zone\":\"%s\",\"verbose_null_exception\":\"%s\"}%n",
                DateTimeUtils.formatForDisplay(input), nullException);
    }
}
