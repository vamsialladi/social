export const SUPPORTED_COUNTRIES = [
  { code: 'IN', label: 'India', dialCode: '+91', digits: 10, minDigits: 10, maxDigits: 10, pattern: '^[6-9]\\d{9}$', placeholder: 'Enter 10-digit mobile number' },
  { code: 'US', label: 'United States', dialCode: '+1', digits: 10, minDigits: 10, maxDigits: 10, pattern: '^[2-9]\\d{9}$', placeholder: 'Enter 10-digit mobile number' },
  { code: 'GB', label: 'United Kingdom', dialCode: '+44', digits: 10, minDigits: 10, maxDigits: 10, pattern: '^7\\d{9}$', placeholder: 'Enter 10-digit mobile number' },
  { code: 'CA', label: 'Canada', dialCode: '+1', digits: 10, minDigits: 10, maxDigits: 10, pattern: '^[2-9]\\d{9}$', placeholder: 'Enter 10-digit mobile number' },
  { code: 'AU', label: 'Australia', dialCode: '+61', digits: 9, minDigits: 9, maxDigits: 9, pattern: '^4\\d{8}$', placeholder: 'Enter 9-digit mobile number' },
  { code: 'AE', label: 'UAE', dialCode: '+971', digits: 9, minDigits: 9, maxDigits: 9, pattern: '^5\\d{8}$', placeholder: 'Enter 9-digit mobile number' },
  { code: 'DE', label: 'Germany', dialCode: '+49', digits: 11, minDigits: 10, maxDigits: 11, pattern: '^1[5-7]\\d{8,9}$', placeholder: 'Enter mobile number' },
  { code: 'SG', label: 'Singapore', dialCode: '+65', digits: 8, minDigits: 8, maxDigits: 8, pattern: '^[89]\\d{7}$', placeholder: 'Enter 8-digit mobile number' },
];

export const normalizeEmail = (value = '') => String(value).trim().toLowerCase();

export const normalizePhoneInput = (value = '') => String(value).trim();

export function getEmailValidationError(value = '') {
  const raw = typeof value === 'string' ? value : String(value ?? '');
  if (!raw.trim()) {
    return 'Email is required.';
  }
  if (/\s/.test(raw)) {
    return 'Email cannot contain spaces.';
  }
  if (raw.length > 254) {
    return 'Please enter a valid email address.';
  }
  const atIndex = raw.indexOf('@');
  if (atIndex <= 0 || atIndex !== raw.lastIndexOf('@') || atIndex === raw.length - 1) {
    return 'Please enter a valid email address.';
  }
  const local = raw.slice(0, atIndex);
  const domain = raw.slice(atIndex + 1);
  if (
    local.length > 64
    || local.startsWith('.')
    || local.endsWith('.')
    || local.includes('..')
    || !/^[A-Za-z0-9._%+-]+$/.test(local)
  ) {
    return 'Please enter a valid email address.';
  }
  if (
    domain.startsWith('.')
    || domain.endsWith('.')
    || domain.includes('..')
    || !domain.includes('.')
  ) {
    return 'Please enter a valid email address.';
  }
  const labels = domain.split('.');
  if (
    labels.length < 2
    || labels.some((label) => !/^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$/.test(label))
  ) {
    return 'Please enter a valid email address.';
  }
  if (!/^[A-Za-z]{2,24}$/.test(labels[labels.length - 1])) {
    return 'Please enter a valid email address.';
  }
  return '';
}

export function validatePhoneInput(value = '', countryObj = SUPPORTED_COUNTRIES[0], { required = true } = {}) {
  if (!countryObj) {
    return 'Country code is required.';
  }
  const raw = typeof value === 'string' ? value : String(value ?? '');
  if (!raw.trim()) {
    return required ? 'Phone number is required.' : '';
  }
  if (/\s/.test(raw) || /[^0-9]/.test(raw)) {
    return 'Please enter a valid phone number.';
  }
  if (countryObj.code === 'IN') {
    if (raw.length !== 10) {
      return 'Indian phone number must contain exactly 10 digits.';
    }
    if (!/^[6-9]/.test(raw)) {
      return 'Indian phone number must start with 6, 7, 8, or 9.';
    }
    return '';
  }
  const minDigits = countryObj.minDigits ?? countryObj.digits;
  const maxDigits = countryObj.maxDigits ?? countryObj.digits;
  if ((minDigits && raw.length < minDigits) || (maxDigits && raw.length > maxDigits)) {
    return 'Please enter a valid phone number.';
  }
  if (countryObj.pattern && !new RegExp(countryObj.pattern).test(raw)) {
    return 'Please enter a valid phone number.';
  }
  return '';
}

export function resolveCountryFromProfile(rawPhone = '', explicitCountry = '', explicitCountryCode = '') {
  const byCode = SUPPORTED_COUNTRIES.find(
    (c) => explicitCountry && c.code.toUpperCase() === String(explicitCountry).trim().toUpperCase(),
  );
  if (byCode) return byCode;

  const trimmedDial = String(explicitCountryCode || '').trim();
  if (trimmedDial) {
    const normalizedDial = trimmedDial.startsWith('+') ? trimmedDial : `+${trimmedDial}`;
    const byDial = SUPPORTED_COUNTRIES.find((c) => c.dialCode === normalizedDial);
    if (byDial) return byDial;
  }

  const phoneStr = String(rawPhone || '').trim();
  if (phoneStr.startsWith('+')) {
    const byLongestDial = [...SUPPORTED_COUNTRIES]
      .sort((a, b) => b.dialCode.length - a.dialCode.length)
      .find((c) => phoneStr.startsWith(c.dialCode));
    if (byLongestDial) return byLongestDial;
  }

  return SUPPORTED_COUNTRIES[0];
}

export function extractNationalDigits(rawPhone = '', countryObj = SUPPORTED_COUNTRIES[0]) {
  if (!rawPhone) return '';
  const maxLen = countryObj?.maxDigits ?? countryObj?.digits ?? 11;
  const phoneStr = String(rawPhone).trim();
  let digits = phoneStr.replace(/\D/g, '');
  const dialDigits = (countryObj?.dialCode || '+91').replace(/\D/g, '');
  if (phoneStr.startsWith('+') && dialDigits && digits.startsWith(dialDigits)) {
    digits = digits.slice(dialDigits.length);
  } else if (countryObj?.code === 'IN' && digits.length === 12 && digits.startsWith('91')) {
    digits = digits.slice(2);
  } else if (digits.length === 11 && digits.startsWith('0')) {
    digits = digits.slice(1);
  }
  return digits.slice(0, maxLen);
}
