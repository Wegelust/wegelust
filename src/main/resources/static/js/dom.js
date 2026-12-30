/** A new element with a class and a text. */
export function element(name, className, text = "") {
	const result = document.createElement(name);
	result.className = className;
	result.textContent = text;
	return result;
}
