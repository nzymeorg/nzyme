import {filteredLink, macFilter} from "../../ethernet/assets/details/AssetProfileHelpers";

const escapeRegex = (value) => value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

export function addressPivot(title, route, field, cidr) {
  if (!cidr) {
    return null;
  }

  const filters = {};
  filters[field] = [{field: field, operator: cidr.includes("/") ? "in_cidr" : "equals", value: cidr}];

  return {title: title, to: filteredLink(route, filters)};
}

export function macPivot(title, route, field, mac) {
  return mac ? {title: title, to: filteredLink(route, macFilter(field, mac))} : null;
}

// A domain also stands for its subdomains.
export function domainPivot(title, route, field, domain) {
  if (!domain) {
    return null;
  }

  const filters = {};
  filters[field] = [{field: field, operator: "regex_match", value: "(^|\\.)" + escapeRegex(domain) + "$"}];

  return {title: title, to: filteredLink(route, filters)};
}

// "*" stands for any characters, and "*.example.com" also for "example.com".
export function hostPatternPivot(title, route, field, pattern) {
  if (!pattern) {
    return null;
  }

  if (pattern.startsWith("*.") && !pattern.substring(2).includes("*")) {
    return domainPivot(title, route, field, pattern.substring(2));
  }

  const filters = {};
  filters[field] = pattern.includes("*")
      ? [{field: field, operator: "regex_match", value: "^" + pattern.split("*").map(escapeRegex).join(".*") + "$"}]
      : [{field: field, operator: "equals", value: pattern}];

  return {title: title, to: filteredLink(route, filters)};
}

export function pivotGroups(groups) {
  return groups
      .map((group) => ({title: group.title, links: group.links.filter((link) => !!link)}))
      .filter((group) => group.links.length > 0);
}
