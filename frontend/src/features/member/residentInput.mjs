// Match RosterCrypto.normalize after the existing form's trim step.
// No persistence, transliteration, or automatic modification of a person's name.
export function normalizeResidentContact(value) {
  if (typeof value !== 'string') return null;
  const contact = value.trim();
  if (!/^[0-9+ ()-]{9,30}$/.test(contact)) return null;
  let digits = contact.replace(/[^0-9]/g, '');
  if (contact.startsWith('+') && digits.startsWith('82')) digits = '0' + digits.slice(2);
  return /^01[016789][0-9]{7,8}$/.test(digits) ? digits : null;
}
export function validateResidentInput(name, contact) {
  const normalizedName = typeof name === 'string' ? name.trim() : '';
  const normalizedContact = normalizeResidentContact(contact);
  const nameError = !normalizedName ? '성명을 입력해 주세요.' : normalizedName.length > 100 ? '성명은 100자 이하로 입력해 주세요.' : '';
  const contactError = normalizedContact === null ? '올바른 국내 휴대전화 번호를 입력해 주세요.' : '';
  return { name: normalizedName, contact: normalizedContact, nameError, contactError, valid: !nameError && !contactError };
}
