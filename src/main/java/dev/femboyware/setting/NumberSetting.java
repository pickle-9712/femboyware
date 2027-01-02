package dev.femboyware.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import java.util.Locale;

public class NumberSetting extends Setting<Double> {
	private final double min;
	private final double max;
	private final double step;

	public NumberSetting(String name, String description, double defaultValue, double min, double max, double step) {
		super(name, description, defaultValue);
		this.min = min;
		this.max = max;
		this.step = step;
	}

	@Override
	public void set(Double value) {
		double clamped = Math.max(min, Math.min(max, value));
		double snapped = Math.round((clamped - min) / step) * step + min;
		// Round off floating point noise from the step snapping
		super.set(Math.round(Math.min(max, snapped) * 1e6) / 1e6);
	}

	/** Takes a value as it is, between the slider's steps too, as long as it's in range. Whole-number settings stay whole. */
	public void setExact(double value) {
		if (!Double.isFinite(value)) return;
		double whole = isInteger() ? Math.round(value) : value;
		super.set(Math.round(Math.max(min, Math.min(max, whole)) * 1e6) / 1e6);
	}

	/** A number somebody typed, with a dot or a comma for the decimals, or null if it isn't one. */
	public static Double parse(String text) {
		String number = text.trim().replace(',', '.');
		return number.matches("[-+]?(\\d+\\.?\\d*|\\.\\d+)") ? Double.valueOf(number) : null;
	}

	/** The value as the menus show it. */
	public String display() {
		return display(get());
	}

	/** "0.1 to 1000", for when something outside it was typed. */
	public String displayRange() {
		return display(min) + " to " + display(max);
	}

	private String display(double value) {
		if (isInteger()) return String.valueOf(Math.round(value));
		String text = String.format(Locale.ROOT, "%.4f", value).replaceAll("\\.?0+$", "");
		return text.equals("-0") ? "0" : text;
	}

	public double getMin() {
		return min;
	}

	public double getMax() {
		return max;
	}

	public double getStep() {
		return step;
	}

	public float getFloat() {
		return get().floatValue();
	}

	public int getInt() {
		return (int) Math.round(get());
	}

	public boolean isInteger() {
		return step >= 1 && step == Math.floor(step);
	}

	@Override
	public JsonElement toJson() {
		return new JsonPrimitive(get());
	}

	@Override
	public void fromJson(JsonElement element) {
		// Not snapped to the slider: it may have been typed in
		setExact(element.getAsDouble());
	}
}
