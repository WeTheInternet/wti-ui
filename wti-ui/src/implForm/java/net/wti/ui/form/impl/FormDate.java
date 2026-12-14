package net.wti.ui.form.impl;

import java.util.Objects;

/// Immutable Gregorian date for form input. No instant, clock or time zone is implied.
public final class FormDate {
    public final int year;
    public final int month;
    public final int day;

    /// Years 1 through 9999 fit the four-digit editor.
    public FormDate(final int year, final int month, final int day) {
        if (year < 1 || year > 9999 || month < 1 || month > 12 || day < 1 || day > daysInMonth(year, month)) {
            throw new IllegalArgumentException("Invalid calendar date");
        }
        this.year = year;
        this.month = month;
        this.day = day;
    }

    private static int daysInMonth(final int year, final int month) {
        if (month == 2) {
            return year % 4 == 0 && (year % 100 != 0 || year % 400 == 0) ? 29 : 28;
        }
        return month == 4 || month == 6 || month == 9 || month == 11 ? 30 : 31;
    }

    @Override
    public boolean equals(final Object other) {
        if (!(other instanceof FormDate)) {
            return false;
        }
        final FormDate date = (FormDate) other;
        return year == date.year && month == date.month && day == date.day;
    }

    @Override
    public int hashCode() {
        return Objects.hash(year, month, day);
    }
}
